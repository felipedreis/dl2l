"""Checks S1-S5 of docs/experiments/a6_shadow_pilot_recipe.md: the scene models v3 and v4 in shadow mode inside the creature. Descriptive only.
Run: PYTHONPATH=. ml/.venv/bin/python -m analysis.diagnostics.a6_shadow_checks [--root ml/data_a6_shadow_pilot] [--json out.json]"""
import argparse
import glob
import json

import numpy as np
import pandas as pd

DR = ["hunger", "sleep", "pain", "tedium"]


def trial_frames(base):
    steps = pd.read_parquet(f"{base}/decision_steps.parquet")
    per = pd.read_parquet(f"{base}/decision_percepts.parquet")
    pred = pd.read_parquet(f"{base}/scene_predictions.parquet")
    return steps.sort_values(["creature_key", "cycle"]).reset_index(drop=True), per, pred


def executed_join(steps, per, pred):
    """One row per (cycle, model) for the act the creature took: its predictions, the target's rank, and what happened next."""
    s = steps.copy()
    g = s.groupby("creature_key")
    nxt = (g["cycle"].shift(-1) == s["cycle"] + 1)
    for d in DR:
        s[f"n_h_{d}"] = g[f"h_{d}"].shift(-1)
    s = s[nxt].copy()
    r = per[["creature_key", "cycle", "rank", "object_key"]].rename(columns={"object_key": "target_key"})
    s = s.merge(r, on=["creature_key", "cycle", "target_key"], how="inner")
    n = per[["creature_key", "cycle", "object_key", "distance", "contact"]].copy()
    n["cycle"] -= 1
    n = n.rename(columns={"object_key": "target_key", "distance": "n_distance", "contact": "n_contact"})
    s = s.merge(n, on=["creature_key", "cycle", "target_key"], how="left")
    d0 = per[["creature_key", "cycle", "object_key", "distance"]].rename(columns={"object_key": "target_key", "distance": "distance0"})
    s = s.merge(d0, on=["creature_key", "cycle", "target_key"], how="left")
    s["present_next"] = s["n_distance"].notna()
    s = s.rename(columns={"rank": "target_rank"})
    return s.merge(pred, on=["creature_key", "cycle", "action", "target_rank"], how="inner")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default="ml/data_a6_shadow_pilot")
    ap.add_argument("--json", default=None)
    a = ap.parse_args()
    out = {}
    for cond_dir in sorted(glob.glob(f"{a.root}/*")):
        if not glob.glob(f"{cond_dir}/trial_*"):
            continue
        cond = cond_dir.split("/")[-1]
        frames = [executed_join(*trial_frames(t)) for t in sorted(glob.glob(f"{cond_dir}/trial_*"))]
        steps_all = [trial_frames(t) for t in sorted(glob.glob(f"{cond_dir}/trial_*"))]
        ex = pd.concat(frames, ignore_index=True)
        res = {}
        # S1
        nsteps = sum(len(s[0]) for s in steps_all)
        npred = {m: int((p[2]["model"] == m).sum()) for _, _, p in steps_all[:1] for m in ("v3", "v4")} if steps_all else {}
        cycles_with = {m: int(sum(p[2][p[2]["model"] == m][["creature_key", "cycle"]].drop_duplicates().shape[0] for _, _, p in steps_all)) for m in ("v3", "v4")}
        creatures = sum(s[0]["creature_key"].nunique() for s in steps_all)
        res["S1"] = dict(decisions=nsteps, creatures=int(creatures), cycles_with_predictions=cycles_with, rows_per_cycle={m: float(sum((p[p["model"] == m]).shape[0] for _, _, p in steps_all) / max(1, cycles_with[m])) for m in ("v3", "v4")})
        # S2
        S2 = {}
        for m, g in ex.groupby("model"):
            t = {}
            for d in DR:
                real = g[f"n_h_{d}"] - g[f"h_{d}"]
                t[f"dh_{d}"] = dict(model_mae=float((g[f"d_{d}"] - real).abs().mean()), zero_mae=float(real.abs().mean()), mean_mae=float((real - real.mean()).abs().mean()))
            t["present"] = dict(accuracy=float(((g["p_present"] > .5) == g["present_next"]).mean()), base_rate=float(g["present_next"].mean()))
            k = g[g["present_next"]]
            t["distance_mae"] = dict(model=float((k["distance0"] + k["d_dist"] - k["n_distance"]).abs().mean()), nothing_changes=float((k["distance0"] - k["n_distance"]).abs().mean()))
            t["contact"] = dict(accuracy=float(((k["p_contact"] > .5) == k["n_contact"].astype(bool)).mean()), base_rate=float(k["n_contact"].astype(bool).mean()))
            t["n"] = int(len(g))
            S2[m] = t
        res["S2"] = S2
        # S3
        p = pred_pair(steps_all)
        res["S3"] = p
        # S4: mean predicted change by act (all candidates) against the real mean change of the executed act
        allp = pd.concat([x[2] for x in steps_all], ignore_index=True)
        S4 = {}
        for m in ("v3", "v4"):
            gm = allp[allp["model"] == m].groupby("action")[[f"d_{d}" for d in DR]].mean()
            S4[m] = gm.round(4).to_dict("index")
        real = ex[ex["model"] == "v3"].groupby("action").apply(lambda g: pd.Series({f"d_{d}": float((g[f"n_h_{d}"] - g[f"h_{d}"]).mean()) for d in DR}), include_groups=False)
        S4["real_executed"] = real.round(4).to_dict("index")
        res["S4"] = S4
        # S5: among the acts afforded at the target the creature acted on, where the taken act stands by predicted change of hunger
        S5 = {}
        for m in ("v3", "v4"):
            cand = ex[ex["model"] == m][["creature_key", "cycle", "target_rank", "action", "h_hunger"]]
            allm = allp[allp["model"] == m]
            j = cand.merge(allm, on=["creature_key", "cycle", "target_rank"], suffixes=("", "_c"))
            j["taken"] = j["action"] == j["action_c"]
            j["lower"] = (j["d_hunger"] < j.groupby(["creature_key", "cycle"])["d_hunger"].transform(lambda x: x))  # placeholder, replaced below
            best = j.groupby(["creature_key", "cycle", "target_rank"]).apply(lambda g: float(g.loc[g["taken"], "d_hunger"].iloc[0] <= g["d_hunger"].min() + 1e-9) if g["taken"].any() else np.nan, include_groups=False)
            hb = cand.drop_duplicates(["creature_key", "cycle", "target_rank"]).set_index(["creature_key", "cycle", "target_rank"])["h_hunger"]
            df = pd.DataFrame({"lowest": best, "h": hb}).dropna()
            df["bin"] = pd.cut(df["h"], [-1, 1, 2, 3, 4, 10])
            S5[m] = {str(k): dict(n=int(len(v)), share_taken_has_lowest_predicted_hunger=float(v["lowest"].mean())) for k, v in df.groupby("bin", observed=True)}
        res["S5"] = S5
        out[cond] = res
    print(json.dumps(out, indent=1, default=str))
    if a.json:
        json.dump(out, open(a.json, "w"), indent=1, default=str)


def pred_pair(steps_all):
    allp = pd.concat([x[2] for x in steps_all], ignore_index=True)
    a = allp[allp["model"] == "v3"].set_index(["creature_key", "cycle", "action", "target_rank"])
    b = allp[allp["model"] == "v4"].set_index(["creature_key", "cycle", "action", "target_rank"])
    j = a.join(b, lsuffix="_v3", rsuffix="_v4", how="inner")
    res = {}
    for d in DR + ["dist"]:
        res[f"mean_abs_diff_{d}"] = float((j[f"d_{d}_v3"] - j[f"d_{d}_v4"]).abs().mean())
    res["mean_abs_diff_p_present"] = float((j["p_present_v3"] - j["p_present_v4"]).abs().mean())
    res["mean_abs_diff_p_contact"] = float((j["p_contact_v3"] - j["p_contact_v4"]).abs().mean())
    res["n_pairs"] = int(len(j))
    return res


if __name__ == "__main__":
    main()
