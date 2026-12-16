"""Long rollouts of the scene models on runs of consecutive APPROACH from the approach pilot (docs/experiments/a6_long_rollout_pilot_recipe.md).
Run: PYTHONPATH=. ml/.venv/bin/python -m analysis.diagnostics.a6_long_rollout --pilot <npz> [--json out.json]
Descriptive only: model against the baselines, per seed, no pass/fail."""
import argparse
import json

import numpy as np
import torch

from ml.scene import data as D
import ml.scene.model as M
from ml.scene.model import SceneModel, featurise, push_history, to_batch
from ml.scene.model_window import SceneModelWindow

APPROACH = D.ACTIONS.index("APPROACH")
CKPTS = {"v3": ["a6_scene_v3", "a6_scene_v3_seed1", "a6_scene_v3_seed2"], "v4": ["a6_scene_v4", "a6_scene_v4_seed1"]}


def roll(model, b, dev, steps):
    """Roll APPROACH on the target (slot 0). Returns distance [B,steps], contact [B,steps] bool, alive [B,steps] bool of the target."""
    typ, dist, sin, cos, contact, alive, h = b["typ"], b["dist"].clone(), b["sin"].clone(), b["cos"].clone(), b["contact"].clone(), b["mask"].clone(), b["h"].clone()
    is_self = typ == D.SELF
    B, S = typ.shape
    is_t = torch.zeros(B, S, dtype=torch.bool, device=dev)
    is_t[:, 0] = True
    pa, pd = b["prev_action"].clone(), b["prev_dh"].clone()
    act = torch.full((B,), APPROACH, device=dev)
    tr, tc, ta = (torch.zeros(B, steps, device=dev) for _ in range(3))
    for j in range(steps):
        feat = featurise(typ, dist, sin, cos, contact, alive)
        with torch.no_grad():
            o = model(feat, alive, is_t & alive, act, h, pa, pd)
        dist = torch.where(is_self, dist, (dist + D.VISION * o["geo"][..., 0]).clamp(min=0))
        sin = torch.where(is_self, sin, sin + o["geo"][..., 1])
        cos = torch.where(is_self, cos, cos + o["geo"][..., 2])
        n = torch.sqrt(sin ** 2 + cos ** 2).clamp(min=1e-6)
        sin, cos = torch.where(is_self, sin, sin / n), torch.where(is_self, cos, cos / n)
        contact = torch.where(is_self, contact, torch.sigmoid(o["contact"]) > 0.5)
        alive = alive & (is_self | (torch.sigmoid(o["present"]) > 0.5))
        h = h + o["dh"]
        pa, pd = push_history(pa, pd, act, o["dh"])
        tr[:, j], tc[:, j], ta[:, j] = dist[:, 0], contact[:, 0].float(), alive[:, 0].float()
    return tr.cpu().numpy(), tc.cpu().numpy() > 0.5, ta.cpu().numpy() > 0.5


def load(name, dev):
    ck = torch.load(f"ml/checkpoints/{name}/scene_model.pt", map_location=dev)
    M.USE_WINDOW = bool(ck.get("window", False))
    M.USE_PHASE = False
    M.WINDOW_LEN = None
    m = (SceneModelWindow() if M.USE_WINDOW else SceneModel(history=ck.get("history", False))).to(dev)
    m.load_state_dict(ck["state"], strict=False)
    return m.eval()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pilot", required=True)
    ap.add_argument("--train", default="ml/data_prepared_a6_scene/train.npz")
    ap.add_argument("--json", default=None)
    a = ap.parse_args()
    dev = "mps" if torch.backends.mps.is_available() else "cpu"
    d = dict(np.load(a.pilot))
    tr = dict(np.load(a.train))
    N = len(d["action"])
    app = d["action"] == APPROACH
    same = lambda i, j: d["creature"][i] == d["creature"][j] and d["trial_id"][i] == d["trial_id"][j] and d["cycle"][j] == d["cycle"][i] + 1 and d["tkey"][i] == d["tkey"][j]
    run = np.zeros(N, int)
    for i in range(N - 1, -1, -1):
        if app[i]:
            run[i] = 1 + (run[i + 1] if i + 1 < N and app[i + 1] and same(i, i + 1) else 0)
    start = np.array([app[i] and not (i > 0 and app[i - 1] and same(i - 1, i)) for i in range(N)])
    st = np.nonzero(start)[0]
    L = run[st]
    a_rows = (tr["action"] == APPROACH) & tr["n_present"][:, 0] & (tr["dist"][:, 0] > 30)
    step = float((tr["dist"][a_rows, 0] - tr["n_dist"][a_rows, 0]).mean())
    d0 = d["dist"][:, 0]
    long_ = st[L >= 10]
    L_long = L[L >= 10]
    mid = st[(L >= 3) & (L <= 9) & (d0[st] > 20)]
    L_mid = L[(L >= 3) & (L <= 9) & (d0[st] > 20)]
    print(f"constant step {step:.2f}; long runs {len(long_)}, medium runs (3-9) {len(mid)}")
    STEPS = [1, 2, 3, 5, 8, 10, 12, 15]
    out = {"constant_step": step, "n_long": int(len(long_)), "n_mid": int(len(mid)), "baseline": {}, "models": {}}
    # baselines on the long runs: real distance at start+j (row of the same run)
    for j in STEPS:
        ok = L_long > j
        real = d0[long_[ok] + j]
        start_d = d0[long_[ok]]
        out["baseline"][j] = dict(n=int(ok.sum()), copy_mae=float(np.abs(start_d - real).mean()), constant_step_mae=float(np.abs(np.maximum(start_d - j * step, 0) - real).mean()))
    for fam, names in CKPTS.items():
        out["models"][fam] = {}
        for nm in names:
            model = load(nm, dev)
            r = {}
            tr_l, tc_l, ta_l = roll(model, to_batch(d, long_, dev), dev, 25)
            r["dist_mae"] = {}
            for j in STEPS:
                ok = L_long > j
                r["dist_mae"][j] = float(np.abs(tr_l[ok, j - 1] - d0[long_[ok] + j]).mean())
            # contact: first predicted contact step (1-based) vs run length (real contact at the end of the run)
            has = tc_l.any(1)
            k = np.where(has, tc_l.argmax(1) + 1, 26)
            real_k = L_long
            r["contact"] = dict(predicts_within_25=float(has.mean()), within_3_of_real=float((np.abs(k - real_k) <= 3).mean()), early_before_5=float((k < 5).mean()),
                                median_pred=float(np.median(k[has])) if has.any() else None, median_real=float(np.median(real_k)))
            gone_long = ~ta_l[np.arange(len(long_)), np.minimum(real_k, 25) - 1]
            r["target_gone_at_run_end_on_long"] = float(gone_long.mean())
            tr_m, tc_m, ta_m = roll(model, to_batch(d, mid, dev), dev, 9)
            real_alive = d["n_present"][mid + L_mid - 1, 0]
            pred_alive = ta_m[np.arange(len(mid)), L_mid - 1]
            r["mid_alive_agree"] = float((real_alive == pred_alive).mean())
            r["mid_real_alive"] = float(real_alive.mean())
            r["mid_pred_alive"] = float(pred_alive.mean())
            out["models"][fam][nm] = r
    print("\nDistance MAE on long runs (units)")
    print("steps          " + "".join(f"{j:>8}" for j in STEPS))
    print("nothing change " + "".join(f"{out['baseline'][j]['copy_mae']:8.1f}" for j in STEPS))
    print("constant step  " + "".join(f"{out['baseline'][j]['constant_step_mae']:8.1f}" for j in STEPS))
    for fam, ms in out["models"].items():
        for nm, r in ms.items():
            print(f"{nm:<15}" + "".join(f"{r['dist_mae'][j]:8.1f}" for j in STEPS))
    print("\nContact / target loss")
    for fam, ms in out["models"].items():
        for nm, r in ms.items():
            c = r["contact"]
            print(f"{nm:<18} contact<=25: {c['predicts_within_25']:.2f}  within3: {c['within_3_of_real']:.2f}  early<5: {c['early_before_5']:.2f}  med pred/real {c['median_pred']}/{c['median_real']}  gone@end(long): {r['target_gone_at_run_end_on_long']:.2f}  mid alive agree {r['mid_alive_agree']:.2f} (real {r['mid_real_alive']:.2f} pred {r['mid_pred_alive']:.2f})")
    if a.json:
        json.dump(out, open(a.json, "w"), indent=1)


if __name__ == "__main__":
    main()
