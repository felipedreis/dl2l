"""Offline replay of recorded pain events with a time-based recovery rate. Read-only on the data.

Usage: python3 -I analysis/diagnostics/pain_recovery_replay.py <data-dir>   (data-dir = ml/data_a6_planner_v7_arbiter)

Inputs per creature (arm, trial): drive_outcomes events, behavioural_efficiency times (one per cognitive cycle = the tick clock),
decision_steps (one row per cycle, recorded h_pain). Events replayed (intended size, not the clamped realized one):
  BASELINE + object CACTUS + d_pain > 0   -> contact  +0.3
  EAT      + object CACTUS + d_pain > 0   -> bite     +0.7
  EAT      + object ALOE   + d_pain < 0   -> aloe     -0.5
Rules: floor 0.18, cap 7, recovery only while pain > 0.2, dt-weighted: step = rate * dt * 30 (rate per nominal cycle).
Scenario A: all recorded events. Scenario B: a contact event counts only when it opens a touch (gap since the previous contact event
> TOUCH_GAP_MS); bites and aloe as recorded. "old" row: continuous recovery of OLD_PER_S pain per second after every event (the present
loop, about 6 steps/ms x 0.005 in one sampled bite, taken from docs/reports/a6_v7_cactus_note.md); it is a check of the replay, not a rate.
Order per tick: apply events with time <= tick time, SAMPLE pain (the decision reads this), then apply recovery of this tick.
"""
import sys
import numpy as np
import duckdb

FLOOR, THRESH, CAP, HZ = 0.18, 0.2, 7.0, 30.0
SIZE = {"contact": 0.3, "bite": 0.7, "aloe": -0.5}
RATES = {"old": None, "0.005": 0.005, "0.02": 0.02, "0.05": 0.05}
ARMS = ("arbiter", "planner_v7")
TOUCH_GAP_MS, OLD_PER_S = 200, 30.0
SCENARIOS = ("A all contact events", "B contact once per touch")


def load(data, arm):
    q = lambda t: f"read_parquet('{data}/{arm}/trial_*/{t}.parquet', union_by_name=true)"
    ev = duckdb.sql(f"""select trial, creature_key, time,
        case when action='BASELINE' and object_type='CACTUS' and d_pain>0 then 'contact'
             when action='EAT' and object_type='CACTUS' and d_pain>0 then 'bite'
             when action='EAT' and object_type='ALOE' and d_pain<0 then 'aloe' end as kind
        from {q('drive_outcomes')} where kind is not null order by trial, creature_key, time""").fetchnumpy()
    clk = duckdb.sql(f"select trial, creature_key, time from {q('behavioural_efficiency')} order by trial, creature_key, time").fetchnumpy()
    dec = duckdb.sql(f"select trial, creature_key, cycle, h_pain from {q('decision_steps')} order by trial, creature_key, cycle").fetchnumpy()
    return ev, clk, dec


def replay_old(times, ev_t, ev_d):
    pain, j, last, out = FLOOR, 0, None, np.empty(len(times))
    def decay(to):
        nonlocal pain, last
        if last is not None and pain > THRESH:
            pain = max(THRESH, pain - OLD_PER_S * (to - last) / 1000.0)
        last = to
    for k, t in enumerate(times):
        while j < len(ev_t) and ev_t[j] <= t:
            decay(ev_t[j]); pain = min(CAP, max(FLOOR, pain + ev_d[j])); j += 1
        decay(t); out[k] = pain
    return out


def replay(times, ev_t, ev_d, rate):
    """Returns pain sampled at each tick (before this tick's recovery) and the array of pain after each event."""
    pain, j, n = FLOOR, 0, len(times)
    out = np.empty(n); prev = None; after_event = []
    for k in range(n):
        t = times[k]
        while j < len(ev_t) and ev_t[j] <= t:
            pain = min(CAP, max(FLOOR, pain + ev_d[j])); j += 1
        out[k] = pain
        ce = 1.0 if prev is None else (t - prev) / 1000.0 * HZ
        prev = t
        if pain > THRESH:
            pain = max(THRESH, pain - rate * ce)
    return out


def main(data):
    for arm in ARMS:
        ev, clk, dec = load(data, arm)
        keys = sorted(set(zip(clk["trial"].tolist(), clk["creature_key"].tolist())))
        stats = {(sc, name): {"pain": [], "next_bite": [], "tenth_bite": [], "max_c": []} for sc in SCENARIOS for name in RATES}
        tot = {"contact": 0, "onset": 0, "bite": 0, "aloe": 0, "secs": 0.0, "run_events": 0, "run_secs": 0.0}
        recorded = []
        for key in keys:
            m = (clk["trial"] == key[0]) & (clk["creature_key"] == key[1]); times = clk["time"][m].astype(np.int64)
            e = (ev["trial"] == key[0]) & (ev["creature_key"] == key[1])
            et, ek = ev["time"][e].astype(np.int64), ev["kind"][e]
            order = np.argsort(et, kind="stable"); et, ek = et[order], ek[order]
            dm = (dec["trial"] == key[0]) & (dec["creature_key"] == key[1]); ncyc = int(dm.sum())
            recorded.append(dec["h_pain"][dm])
            tot["secs"] += (times[-1] - times[0]) / 1000.0
            for kind in ("contact", "bite", "aloe"):
                tot[kind] += int((ek == kind).sum())
            ct = et[ek == "contact"]
            gap = np.diff(ct, prepend=ct[0] - 10 * TOUCH_GAP_MS) if len(ct) else ct
            onset_mask = gap > TOUCH_GAP_MS
            tot["onset"] += int(onset_mask.sum())
            in_run = ~onset_mask                       # events that continue a touch: n-1 events per run, over the run's length
            tot["run_events"] += int(in_run.sum())
            tot["run_secs"] += float(gap[in_run].sum()) / 1000.0
            for sc in SCENARIOS:
                keep = np.ones(len(et), bool)
                if sc.startswith("B"):
                    cidx = np.flatnonzero(ek == "contact"); keep[cidx[~onset_mask]] = False
                t2, k2 = et[keep], ek[keep]
                d2 = np.array([SIZE[k] for k in k2])
                for name, rate in RATES.items():
                    p = (replay_old(times, t2, d2) if rate is None else replay(times, t2, d2, rate))[:ncyc]
                    s = stats[(sc, name)]; s["pain"].append(p); s["max_c"].append(p.max())
                    for b in np.searchsorted(times, t2[k2 == "bite"], side="right"):   # first tick strictly after the bite
                        if b < ncyc: s["next_bite"].append(p[b])
                        if b + 9 < ncyc: s["tenth_bite"].append(p[b + 9])
        rec = np.concatenate(recorded)
        print(f"\n=== {arm}: {len(keys)} creatures, {tot['secs']:.0f} creature-seconds, {len(rec)} decisions")
        print(f"    events: contact {tot['contact']} (touch onsets {tot['onset']}), bite {tot['bite']}, aloe {tot['aloe']}")
        print(f"    per creature-second: contact {tot['contact']/tot['secs']:.3f}, onsets {tot['onset']/tot['secs']:.3f}, bite {tot['bite']/tot['secs']:.4f}, aloe {tot['aloe']/tot['secs']:.4f}")
        print(f"    inside a touch: {tot['run_events']/tot['run_secs']:.1f} contact events per second of touch")
        print(f"    RECORDED h_pain: median {np.median(rec):.3f} p95 {np.percentile(rec,95):.3f} max {rec.max():.3f} >0.205 {np.mean(rec>0.205):.4f} >2 {np.mean(rec>2):.5f}")
        for sc in SCENARIOS:
            print(f"  scenario {sc}")
            for name in RATES:
                s = stats[(sc, name)]; p = np.concatenate(s["pain"]); nb = np.array(s["next_bite"]); tb = np.array(s["tenth_bite"])
                print(f"    rate {name:6s} median {np.median(p):.3f} p95 {np.percentile(p,95):.3f} max {p.max():.2f} >0.205 {np.mean(p>0.205):.4f} >2 {np.mean(p>2):.5f}"
                      f" | bite->next decision median {np.median(nb):.3f}; 10th decision median {np.median(tb):.3f}"
                      f" | at 7: {np.mean(p>=CAP-1e-9):.4f} of decisions, {int(np.sum(np.array(s['max_c'])>=CAP-1e-9))}/{len(keys)} creatures")


if __name__ == "__main__":
    main(sys.argv[1])
