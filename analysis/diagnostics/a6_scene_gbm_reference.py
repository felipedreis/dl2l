"""The `gbm` row of the comparison table (docs/experiments/a6_scene_comparison_recipe.md): a reference for what a per-object learner reaches. Gradient-boosted
models fitted on the training trials, applied to EVERY object of the scene (it still predicts the whole scene; it just does not let objects see each other).
Per-object features: act, is-target, type, contact, distance, bearing, slot count, previous act, drives, last change of the drives. Drives: one model per
drive on (act, target type, target contact, drives, previous act, last change). No rollouts (reference only). Writes per-creature metrics for the comparison."""
import argparse
import json

import numpy as np
from sklearn.ensemble import HistGradientBoostingClassifier, HistGradientBoostingRegressor

from analysis.diagnostics.a6_scene_compare import DATA, groups_of, metrics_from_outputs
from ml.scene import data as D

KEYS = ["typ", "mask", "key", "dist", "sin", "cos", "contact", "n_present", "n_dist", "action", "h", "dh", "tkey", "prev_action", "prev_dh", "cycle", "creature", "trial_id"]


def load(path, n=None, seed=0):
    z = np.load(path)
    d = {k: z[k] for k in KEYS}
    if n and n < len(d["action"]):
        i = np.sort(np.random.default_rng(seed).choice(len(d["action"]), n, replace=False))
        d = {k: v[i] for k, v in d.items()}
    return d


def slot_features(d):
    m = d["mask"] & (d["typ"] != D.SELF)
    r, s = np.nonzero(m)
    ist = (d["key"] == d["tkey"][:, None])[r, s]
    cnt = d["mask"].sum(1)[r]
    X = np.column_stack([d["action"][r], ist, d["typ"][r, s], d["contact"][r, s], np.minimum(d["dist"][r, s], 400), d["sin"][r, s], d["cos"][r, s], cnt,
                         d["prev_action"][r], d["h"][r], d["prev_dh"][r]])
    return X, r, s


def row_features(d):
    ti = np.argmax((d["key"] == d["tkey"][:, None]) & d["mask"], 1)
    r = np.arange(len(ti))
    return np.column_stack([d["action"], d["typ"][r, ti], d["contact"][r, ti], d["h"], d["prev_action"], d["prev_dh"]])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--json", default="docs/reports/figures/a6_scene_compare/gbm_per_creature.json")
    ap.add_argument("--train-rows", type=int, default=400_000)
    args = ap.parse_args()
    tr, va = load(f"{DATA}/train.npz", args.train_rows), load(f"{DATA}/val.npz")
    gid = groups_of(va)
    Xt, rt, st = slot_features(tr)
    Xv, rv, sv = slot_features(va)
    cat = [0, 1, 2, 3, 8]
    present = HistGradientBoostingClassifier(max_iter=300, categorical_features=cat, random_state=0).fit(Xt, tr["n_present"][rt, st])
    pres = np.zeros(va["mask"].shape, np.float32)
    pres[rv, sv] = present.predict_proba(Xv)[:, 1]
    gt = tr["n_present"][rt, st] & (tr["n_dist"][rt, st] < D.VISION) & (tr["dist"][rt, st] < D.VISION)
    reg = HistGradientBoostingRegressor(max_iter=300, categorical_features=cat, random_state=0, loss="absolute_error").fit(Xt[gt], (tr["n_dist"] - tr["dist"])[rt, st][gt])
    dist = va["dist"].copy()
    dist[rv, sv] = va["dist"][rv, sv] + reg.predict(Xv)
    Rt, Rv = row_features(tr), row_features(va)
    dh = np.zeros((len(va["action"]), 4), np.float32)
    for j in range(4):
        dh[:, j] = HistGradientBoostingRegressor(max_iter=300, categorical_features=[0, 1, 2, 7], random_state=0).fit(Rt, tr["dh"][:, j]).predict(Rv)
    met = metrics_from_outputs(dict(present=pres, dist=dist, dh=dh), va, gid)
    json.dump({k: [None if np.isnan(x) else float(x) for x in v] for k, v in met.items()}, open(args.json, "w"))
    print("written", args.json, {k: round(float(np.nanmean(v)), 5) for k, v in met.items()})


if __name__ == "__main__":
    main()
