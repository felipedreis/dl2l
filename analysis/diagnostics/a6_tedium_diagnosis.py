"""Why do the neural scene models miss the tedium floor? (the tree model gets it almost exactly)

1. What the simulator does: the change of tedium per act and its dependence on the tedium level (the floor).
2. Where the neural errors are: by distance of the tedium level above the floor, v3 and v4 against the gradient-boosted reference.
3. Response curve: vary only the tedium level of the same decisions and look at the forecast.
Run: ml/.venv/bin/python -m analysis.diagnostics.a6_tedium_diagnosis"""
import json

import numpy as np
import torch
from sklearn.ensemble import HistGradientBoostingRegressor

import ml.scene.model as M
from analysis.diagnostics.a6_scene_gbm_reference import load, row_features
from ml.scene import data as D
from ml.scene.model import featurise, to_batch
from ml.scene.model_variants import build

ACT = {a: i for i, a in enumerate(D.ACTIONS)}
DATA = "ml/data_prepared_a6_scene_w24"
T = 3   # tedium index
FLOOR = 0.18


def predict(path, va, dev, shift=None):
    ck = torch.load(path, map_location=dev)
    model = build(ck).to(dev)
    model.load_state_dict(ck["state"], strict=False)
    model.eval()
    N = len(va["action"])
    out = np.zeros(N, np.float32)
    for s in range(0, N, 8192):
        i = np.arange(s, min(s + 8192, N))
        b = to_batch(va, i, dev)
        h = b["h"].clone()
        if shift is not None:
            h[:, T] = shift
        feat = featurise(b["typ"], b["dist"], b["sin"], b["cos"], b["contact"], b["mask"])
        with torch.no_grad():
            out[i] = model(feat, b["mask"], b["is_target"], b["action"], h, b["prev_action"], b["prev_dh"])["dh"][:, T].cpu().numpy()
    return out


def main():
    dev = "mps" if torch.backends.mps.is_available() else "cpu"
    va = dict(np.load(f"{DATA}/val.npz"))
    tr = load(f"{DATA}/train.npz", 400_000)
    act, y, ht = va["action"], va["dh"][:, T], va["h"][:, T]
    res = {}
    # ---- 1. the simulator
    print("1. tedium change by act (validation): median, share of rows at that median")
    for a, k in ACT.items():
        m = act == k
        med = np.median(y[m])
        print(f"   {a:9s} median {med:+.3f}  share {np.mean(np.abs(y[m] - med) < 1e-3):.2f}  mean |h-floor| {np.mean(ht[m] - FLOOR):.2f}")
    w = act == ACT["WANDER"]
    print("   WANDER: true change by tedium level (mean true change; the rule max(-0.05, floor - h) is the clamp)")
    edges = [0.18, 0.185, 0.19, 0.20, 0.21, 0.22, 0.23, 0.24, 0.26, 0.30, 0.5]
    for lo, hi in zip(edges[:-1], edges[1:]):
        m = w & (ht >= lo) & (ht < hi)
        if m.sum() > 100:
            print(f"   h in [{lo:.3f},{hi:.3f}) n={m.sum():6d} true change mean {y[m].mean():+.4f}  share exactly -0.05 {np.mean(np.abs(y[m] + 0.05) < 1e-3):.2f}  share 0 {np.mean(np.abs(y[m]) < 1e-4):.2f}")
    # ---- 2. errors by distance above the floor
    print("\n2. mean absolute error of the tedium forecast by distance of the tedium level above the floor (all acts)")
    M.USE_WINDOW = False
    p3 = predict("ml/checkpoints/a6_scene_v3/scene_model.pt", va, dev)
    M.USE_WINDOW = True
    p4 = predict("ml/checkpoints/a6_scene_v4/scene_model.pt", va, dev)
    M.USE_WINDOW = False
    gb = HistGradientBoostingRegressor(max_iter=300, categorical_features=[0, 1, 2, 7], random_state=0).fit(row_features(tr), tr["dh"][:, T])
    pg = gb.predict(row_features(va))
    bins = [(0.18, 0.20), (0.20, 0.23), (0.23, 0.30), (0.30, 0.6), (0.6, 8)]
    total = {"v3": np.abs(p3 - y).sum(), "v4": np.abs(p4 - y).sum(), "gbm": np.abs(pg - y).sum()}
    res["bins"] = []
    for lo, hi in bins:
        m = (ht >= lo) & (ht < hi)
        e = {n: float(np.abs(p - y)[m].mean()) for n, p in (("v3", p3), ("v4", p4), ("gbm", pg))}
        sh = {n: float(np.abs(p - y)[m].sum() / total[n]) for n, p in (("v3", p3), ("v4", p4), ("gbm", pg))}
        print(f"   h in [{lo:.2f},{hi:.2f}) n={m.sum():7d} ({m.mean() * 100:4.1f}% of rows)  MAE v3 {e['v3']:.5f} v4 {e['v4']:.5f} gbm {e['gbm']:.5f} | share of the total error v3 {sh['v3']:.2f} v4 {sh['v4']:.2f} gbm {sh['gbm']:.2f}")
        res["bins"].append(dict(lo=lo, hi=hi, n=int(m.sum()), mae=e, share=sh))
    # ---- 3. response curve: same decisions, only the tedium level changes
    print("\n3. response curve on WANDER decisions: forecast of the tedium change as only the tedium level is varied")
    rows = np.nonzero(w & (ht > 0.5) & (ht < 1.5))[0]
    rows = rows[np.random.default_rng(0).choice(len(rows), 4000, replace=False)]
    sub = {k: v[rows] for k, v in va.items()}
    grid = np.round(np.arange(0.10, 0.34, 0.01), 3)
    curve = {"v3": [], "v4": []}
    for g in grid:
        M.USE_WINDOW = False
        curve["v3"].append(float(predict("ml/checkpoints/a6_scene_v3/scene_model.pt", sub, dev, shift=float(g)).mean()))
        M.USE_WINDOW = True
        curve["v4"].append(float(predict("ml/checkpoints/a6_scene_v4/scene_model.pt", sub, dev, shift=float(g)).mean()))
    M.USE_WINDOW = False
    truth = [float(max(-0.05, FLOOR - g) if g > FLOOR else 0.0) for g in grid]
    print("   h      true-rule   v3      v4")
    for g, t_, a, b in zip(grid, truth, curve["v3"], curve["v4"]):
        print(f"   {g:.2f}   {t_:+.3f}    {a:+.3f}   {b:+.3f}")
    res["curve"] = dict(grid=grid.tolist(), truth=truth, **curve)
    json.dump(res, open("docs/reports/figures/a6_tedium/diagnosis.json", "w"), indent=1)


if __name__ == "__main__":
    main()
