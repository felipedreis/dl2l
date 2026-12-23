"""The comparison table of docs/experiments/a6_scene_comparison_recipe.md (pre-registered 2026-12-09, run as written).

Validation trial 7 only (trial 8 stays closed). Every metric is computed per validation creature (15 of them), averaged over the three seeds of a
row, and compared with v3 paired by creature: a 95% interval of the mean difference from resampling the creatures (5 000 resamples). A difference is
called detectable only if that interval excludes 0 and |difference| is larger than the wider of the two rows' seed ranges.

Run: ml/.venv/bin/python -m analysis.diagnostics.a6_scene_compare [--json docs/reports/figures/a6_scene_compare/results.json]
(the gbm row comes from analysis/diagnostics/a6_scene_gbm_reference.py, which writes per-creature metrics in the same format)."""
import argparse
import json
import os

import numpy as np
import torch
from sklearn.metrics import roc_auc_score

import ml.scene.model as M
from analysis.diagnostics.a6_scene_offline import keys_of, lookup, tables
from ml.scene import data as D
from ml.scene.model import featurise, push_history, to_batch
from ml.scene.model_variants import build

ACT = {a: i for i, a in enumerate(D.ACTIONS)}
EAT = ACT["EAT"]
FOOD = [0, 1]
DATA = "ml/data_prepared_a6_scene_w24"
CK = "ml/checkpoints"
ROWS = {
    "v3": [f"{CK}/a6_scene_v3/scene_model.pt", f"{CK}/a6_scene_v3_seed1/scene_model.pt", f"{CK}/a6_scene_v3_seed2/scene_model.pt"],
    "v3_noctx": [f"{CK}/a6_cmp/v3_noctx_s{s}/scene_model.pt" for s in range(3)],
    "v2": [f"{CK}/a6_cmp/v2_s{s}/scene_model.pt" for s in range(3)],
    "v3_phase": [f"{CK}/a6_cmp/v3_phase_s{s}/scene_model.pt" for s in range(3)],
    "v4": [f"{CK}/a6_scene_v4/scene_model.pt", f"{CK}/a6_scene_v4_seed1/scene_model.pt", f"{CK}/a6_cmp/v4_s2/scene_model.pt"],
    "v4_w8": [f"{CK}/a6_cmp/v4w8_s{s}/scene_model.pt" for s in range(3)],       # window-length test (docs/experiments/a6_window_length_recipe.md)
    "v4_w48": [f"{CK}/a6_cmp/v4w48_s{s}/scene_model.pt" for s in range(3)],
}
ROW_DATA = {"v4_w48": "ml/data_prepared_a6_scene_w48"}   # rows whose window needs another prepared dataset (same rows, longer window)
SHUFFLED_OF = "v3"
METRICS = ["dist_APPROACH", "dist_AVOID", "dist_ESCAPE", "dist_other", "auc_all", "mse_hunger", "mse_sleep", "mse_pain", "mse_tedium", "hunger_routine_mae",
           "hunger_steps_caught", "sleep_after_SLEEP_mae", "tedium_WANDER_mae", "jaccard_3", "hunger_cum_3"]


def groups_of(va):
    key = va["trial_id"].astype(np.int64) * 1_000_003 + va["creature"]
    _, gid = np.unique(key, return_inverse=True)
    return gid


def per_creature(gid, rows, values, G):
    """Mean of `values` over the rows `rows`, per creature (NaN where a creature has no such row)."""
    w = np.bincount(gid[rows], minlength=G)
    s = np.bincount(gid[rows], weights=values, minlength=G)
    return np.where(w > 0, s / np.maximum(w, 1), np.nan)


def outputs(model, va, dev, perm=None):
    """present probability [N,S], distance after [N,S] (predicted), contact probability, dh [N,4]; with `perm` the history inputs come from other rows."""
    N = len(va["action"])
    pres, dist, dh = np.zeros((N, D.S), np.float32), np.zeros((N, D.S), np.float32), np.zeros((N, 4), np.float32)
    for s in range(0, N, 8192):
        i = np.arange(s, min(s + 8192, N))
        b = to_batch(va, i, dev)
        if perm is not None:
            hb = to_batch(va, perm[i], dev)
            b["prev_action"], b["prev_dh"] = hb["prev_action"], hb["prev_dh"]
        feat = featurise(b["typ"], b["dist"], b["sin"], b["cos"], b["contact"], b["mask"])
        with torch.no_grad():
            o = model(feat, b["mask"], b["is_target"], b["action"], b["h"], b["prev_action"], b["prev_dh"])
        pres[i] = torch.sigmoid(o["present"]).cpu().numpy()
        dist[i] = (b["dist"] + D.VISION * o["geo"][..., 0]).cpu().numpy()
        dh[i] = o["dh"].cpu().numpy()
    return dict(present=pres, dist=dist, dh=dh)


def metrics_from_outputs(out, va, gid):
    """One-step metrics per creature (arrays of length G). `out`: present [N,S], dist [N,S] (predicted next distance or None), dh [N,4] (or None)."""
    G = gid.max() + 1
    res = {}
    mask_ns = va["mask"] & (va["typ"] != D.SELF)
    is_t = (va["key"] == va["tkey"][:, None]) & va["mask"]
    gm = mask_ns & va["n_present"] & (va["n_dist"] < D.VISION)
    act = va["action"]
    if out.get("dist") is not None:
        for a in ("APPROACH", "AVOID", "ESCAPE"):
            r, s = np.nonzero(gm & is_t & (act == ACT[a])[:, None])
            res[f"dist_{a}"] = per_creature(gid, r, np.abs(out["dist"][r, s] - va["n_dist"][r, s]), G)
        r, s = np.nonzero(gm & ~is_t)
        res["dist_other"] = per_creature(gid, r, np.abs(out["dist"][r, s] - va["n_dist"][r, s]), G)
    if out.get("present") is not None:
        a = np.full(G, np.nan)
        for g in range(G):
            r, s = np.nonzero(mask_ns & (gid == g)[:, None])
            y = va["n_present"][r, s]
            if 0 < y.mean() < 1:
                a[g] = roc_auc_score(y, out["present"][r, s])
        res["auc_all"] = a
    if out.get("dh") is not None:
        rows = np.arange(len(act))
        for j, n in enumerate(D.DRIVES):
            res[f"mse_{n}"] = per_creature(gid, rows, (out["dh"][:, j] - va["dh"][:, j]) ** 2, G)
        ne = np.nonzero(act != EAT)[0]
        res["hunger_routine_mae"] = per_creature(gid, ne, np.abs(out["dh"][ne, 0] - va["dh"][ne, 0]), G)
        st = np.nonzero((act != EAT) & (va["dh"][:, 0] > 0.02))[0]
        res["hunger_steps_caught"] = per_creature(gid, st, (out["dh"][st, 0] > 0.015).astype(float), G)
        sl = np.nonzero(va["prev_action"] == ACT["SLEEP"])[0]
        res["sleep_after_SLEEP_mae"] = per_creature(gid, sl, np.abs(out["dh"][sl, 1] - va["dh"][sl, 1]), G)
        wa = np.nonzero(act == ACT["WANDER"])[0]
        res["tedium_WANDER_mae"] = per_creature(gid, wa, np.abs(out["dh"][wa, 3] - va["dh"][wa, 3]), G)
    return res


def rollout_rows(va, n=100_000, seed=0, steps=3):
    N = len(va["action"])
    ok = np.ones(N, bool)
    for j in range(1, steps):
        okj = np.zeros(N, bool)
        okj[:-j] = (va["creature"][j:] == va["creature"][:-j]) & (va["trial_id"][j:] == va["trial_id"][:-j]) & (va["cycle"][j:] == va["cycle"][:-j] + j)
        ok &= okj
    rows = np.nonzero(ok)[0]
    return np.sort(np.random.default_rng(seed).choice(rows, min(n, len(rows)), replace=False))


def rollout_metrics(model, va, rows, gid, dev, perm=None, steps=3):
    """Per creature: Jaccard of the afforded (object, action) sets after `steps` steps and the accumulated hunger error (copy: see `copy_rollout`)."""
    G = gid.max() + 1
    jac, herr = [], []
    for s in range(0, len(rows), 4096):
        idx = rows[s:s + 4096]
        b0 = to_batch(va, idx, dev)
        if perm is not None:
            hb = to_batch(va, perm[idx], dev)
            b0["prev_action"], b0["prev_dh"] = hb["prev_action"], hb["prev_dh"]
        typ, dist, sin, cos, contact, alive, key, h = b0["typ"], b0["dist"].clone(), b0["sin"].clone(), b0["cos"].clone(), b0["contact"].clone(), b0["mask"].clone(), b0["key"], b0["h"].clone()
        is_self = typ == D.SELF
        m0 = b0["mask"].clone()
        h0 = h.clone()
        prev_a, prev_d = b0["prev_action"].clone(), b0["prev_dh"].clone()
        for j in range(steps):
            rj = to_batch(va, idx + j, dev)
            tkey = torch.as_tensor(va["tkey"][idx + j], device=dev)
            is_t = (key == tkey.unsqueeze(1)) & alive
            feat = featurise(typ, dist, sin, cos, contact, alive)
            with torch.no_grad():
                o = model(feat, alive, is_t, rj["action"], h, prev_a, prev_d)
            prev_a, prev_d = push_history(prev_a, prev_d, rj["action"], o["dh"])
            dist = torch.where(is_self, dist, (dist + D.VISION * o["geo"][..., 0]).clamp(min=0))
            sin = torch.where(is_self, sin, sin + o["geo"][..., 1])
            cos = torch.where(is_self, cos, cos + o["geo"][..., 2])
            norm = torch.sqrt(sin ** 2 + cos ** 2).clamp(min=1e-6)
            sin, cos = torch.where(is_self, sin, sin / norm), torch.where(is_self, cos, cos / norm)
            contact = torch.where(is_self, contact, torch.sigmoid(o["contact"]) > 0.5)
            alive = alive & (is_self | (torch.sigmoid(o["present"]) > 0.5))
            h = h + o["dh"]
        eq = (key.unsqueeze(2) == rj["key"].unsqueeze(1)) & rj["mask"].unsqueeze(1)
        has, pos = eq.any(2), eq.float().argmax(2)
        gat = lambda x: torch.gather(x, 1, pos)
        t_present = (has & gat(rj["n_present"])) | (is_self & m0)
        t_contact = gat(rj["n_contact"])
        aff = lambda t, c, mk: D.afforded(t.cpu().numpy(), c.cpu().numpy()) & mk.cpu().numpy()[..., None]
        A_t, A_m = aff(typ, t_contact, t_present), aff(typ, contact, alive)
        inter, uni = (A_m & A_t).sum((1, 2)), (A_m | A_t).sum((1, 2))
        jac.append(np.where(uni > 0, inter / np.maximum(uni, 1), 1.0))
        truth_h = (rj["h"] + rj["dh"]).cpu().numpy() - h0.cpu().numpy()
        herr.append(np.abs((h - h0).cpu().numpy()[:, 0] - truth_h[:, 0]))
    jac, herr = np.concatenate(jac), np.concatenate(herr)
    return per_creature(gid, rows, jac, G), per_creature(gid, rows, herr, G), (rows, truth_h_copy(va, rows, steps))


def truth_h_copy(va, rows, steps):
    """Accumulated true hunger change over `steps` rows (what 'nothing changes' misses)."""
    return np.abs(sum(va["dh"][rows + j, 0] for j in range(steps)))


def copy_rollout(va, rows, gid, dev, steps=3):
    G = gid.max() + 1
    b0 = to_batch(va, rows, dev) if len(rows) <= 8192 else None
    jac = np.zeros(len(rows))
    for s in range(0, len(rows), 4096):
        idx = rows[s:s + 4096]
        b = to_batch(va, idx, dev)
        rj = to_batch(va, idx + steps - 1, dev)
        key, typ, mask = b["key"], b["typ"], b["mask"]
        eq = (key.unsqueeze(2) == rj["key"].unsqueeze(1)) & rj["mask"].unsqueeze(1)
        has, pos = eq.any(2), eq.float().argmax(2)
        t_present = (has & torch.gather(rj["n_present"], 1, pos)) | ((typ == D.SELF) & mask)
        t_contact = torch.gather(rj["n_contact"], 1, pos)
        aff = lambda t, c, mk: D.afforded(t.cpu().numpy(), c.cpu().numpy()) & mk.cpu().numpy()[..., None]
        A_t, A_c = aff(typ, t_contact, t_present), aff(typ, b["contact"], mask)
        inter, uni = (A_c & A_t).sum((1, 2)), (A_c | A_t).sum((1, 2))
        jac[s:s + 4096] = np.where(uni > 0, inter / np.maximum(uni, 1), 1.0)
    return per_creature(gid, rows, jac, G), per_creature(gid, rows, truth_h_copy(va, rows, steps), G)


def bootstrap_diff(a, b, rng, n=5000):
    d = a - b
    d = d[~np.isnan(d)]
    idx = rng.integers(0, len(d), (n, len(d)))
    m = d[idx].mean(1)
    return float(d.mean()), float(np.percentile(m, 2.5)), float(np.percentile(m, 97.5))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--json", default="docs/reports/figures/a6_scene_compare/results.json")
    ap.add_argument("--gbm", default="docs/reports/figures/a6_scene_compare/gbm_per_creature.json")
    ap.add_argument("--only", default=None, help="comma list of rows (debugging)")
    ap.add_argument("--exclude", default="", help="comma list of checkpoint path fragments to skip (e.g. a training run that is not finished)")
    args = ap.parse_args()
    dev = "mps" if torch.backends.mps.is_available() else "cpu"
    va = dict(np.load(f"{DATA}/val.npz"))
    tr = dict(np.load(f"{DATA}/train.npz"))
    gid = groups_of(va)
    G = int(gid.max() + 1)
    print(f"validation creatures: {G}")
    rrows = rollout_rows(va)
    perm = np.random.default_rng(1).permutation(len(va["action"]))
    per_seed = {}     # row -> seed -> metric -> per-creature array

    # ---- baselines
    tab = tables(tr)
    key, hkey, _ = keys_of(va, np.arange(len(va["action"])))
    mask_ns = va["mask"] & (va["typ"] != D.SELF)
    table_pres = np.zeros(va["mask"].shape, np.float32)
    table_pres[mask_ns] = lookup(tab["pres"], key[mask_ns], tab["prior_pres"])
    copy_out = dict(present=np.ones(va["mask"].shape, np.float32), dist=va["dist"], dh=np.zeros((len(va["action"]), 4), np.float32))
    table_out = dict(present=table_pres, dist=None, dh=lookup(tab["dh"], hkey, 0.0).astype(np.float32))
    base = {}
    base["copy"] = metrics_from_outputs(copy_out, va, gid)
    base["copy"].pop("auc_all", None)
    base["table"] = metrics_from_outputs(table_out, va, gid)
    j, hc = copy_rollout(va, rrows, gid, dev)
    base["copy"]["jaccard_3"], base["copy"]["hunger_cum_3"] = j, hc
    # phase rule (hunger only)
    ne = np.nonzero(va["action"] != EAT)[0]
    rule = np.where(va["cycle"] % 20 == 19, 0.0297, 0.0)
    pr = {"hunger_routine_mae": per_creature(gid, ne, np.abs(rule[ne] - va["dh"][ne, 0]), G)}
    st = np.nonzero((va["action"] != EAT) & (va["dh"][:, 0] > 0.02))[0]
    pr["hunger_steps_caught"] = per_creature(gid, st, (rule[st] > 0.015).astype(float), G)
    base["phase_rule"] = pr

    # ---- neural rows
    todo = [r for r in ROWS if (args.only is None and not r.startswith("v4_w")) or (args.only is not None and r in args.only.split(","))]
    for name in todo:
        per_seed[name] = {}
        vr = va if name not in ROW_DATA else dict(np.load(f"{ROW_DATA[name]}/val.npz"))
        for sd, path in enumerate(ROWS[name]):
            if not os.path.exists(path) or any(x and x in path for x in args.exclude.split(",")):
                print("skipped", path)
                continue
            ck = torch.load(path, map_location=dev)
            model = build(ck).to(dev)
            model.load_state_dict(ck["state"], strict=False)
            model.eval()
            out = outputs(model, vr, dev)
            met = metrics_from_outputs(out, va, gid)
            met["jaccard_3"], met["hunger_cum_3"], _ = rollout_metrics(model, vr, rrows, gid, dev)
            per_seed[name][sd] = met
            print(f"{name} seed {sd}: done", flush=True)
            if name == SHUFFLED_OF:
                out2 = outputs(model, va, dev, perm)
                m2 = metrics_from_outputs(out2, va, gid)
                m2["jaccard_3"], m2["hunger_cum_3"], _ = rollout_metrics(model, va, rrows, gid, dev, perm)
                per_seed.setdefault("v3_shuffled", {})[sd] = m2
    if os.path.exists(args.gbm):
        g = json.load(open(args.gbm))
        per_seed["gbm"] = {0: {k: np.array(v, dtype=float) for k, v in g.items()}}

    # ---- summary
    rng = np.random.default_rng(0)
    summary = {"creatures": G, "rows": {}}
    ref = {k: np.nanmean([per_seed["v3"][s][k] for s in per_seed["v3"]], 0) for k in METRICS if all(k in per_seed["v3"][s] for s in per_seed["v3"])}
    ref_range = {k: (min(np.nanmean(per_seed["v3"][s][k]) for s in per_seed["v3"]), max(np.nanmean(per_seed["v3"][s][k]) for s in per_seed["v3"])) for k in ref}
    for name, seeds in list(per_seed.items()) + [(b, {0: m}) for b, m in base.items()]:
        entry = {}
        for k in METRICS:
            if not all(k in seeds[s] for s in seeds):
                continue
            vec = np.nanmean([seeds[s][k] for s in seeds], 0)
            means = [float(np.nanmean(seeds[s][k])) for s in seeds]
            e = dict(mean=float(np.nanmean(vec)), seed_min=min(means), seed_max=max(means), n_seeds=len(means))
            if name != "v3" and k in ref:
                dm, lo, hi = bootstrap_diff(vec, ref[k], rng)
                width = max(e["seed_max"] - e["seed_min"], ref_range[k][1] - ref_range[k][0])
                e.update(diff_vs_v3=dm, ci_lo=lo, ci_hi=hi, detectable=bool((lo > 0 or hi < 0) and abs(dm) > width))
            entry[k] = e
        summary["rows"][name] = entry
    os.makedirs(os.path.dirname(args.json), exist_ok=True)
    json.dump(summary, open(args.json, "w"), indent=1)
    cache = {n: {str(sd): {k: [None if np.isnan(x) else float(x) for x in v] for k, v in m.items()} for sd, m in seeds.items()} for n, seeds in list(per_seed.items()) + list(base.items() and [(b, {0: m}) for b, m in base.items()])}
    json.dump(cache, open(args.json.replace(".json", "_per_creature.json"), "w"))
    print("written", args.json)


if __name__ == "__main__":
    main()
