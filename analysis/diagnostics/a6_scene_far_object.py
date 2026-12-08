"""Far-object test (docs/plans/jepa-worldmodel-design.md, decision 3): can the model, by rolling APPROACH forward, tell how far away a target is in steps?

Run: ml/.venv/bin/python -m analysis.diagnostics.a6_scene_far_object [--ckpt ml/checkpoints/a6_scene_v3/scene_model.pt] [--json out.json]

A. Strict: runs of consecutive APPROACH decisions on the same target (real consecutive cycles). Roll the model APPROACH by APPROACH from the start of
   the run and compare its distance after j steps with the real one, against two baselines: nothing changes, and a constant step (the mean
   one-step reduction of the train APPROACH rows).
B. Loose: from every APPROACH decision at distance 30-150 whose target the creature later reaches (contact within 60 cycles, still in the scene),
   count the APPROACH decisions on that target until contact (the real number of approach steps; the creature interleaves other acts, which are
   not counted) and compare with the number of steps the model needs when rolled APPROACH by APPROACH until it predicts contact; the baseline is
   distance / constant step. No pass/fail rule: the numbers are read next to the baselines."""
import argparse
import json

import numpy as np
import torch

from ml.scene import data as D
import ml.scene.model as M
from ml.scene.model import SceneModel, featurise, push_history, to_batch
from ml.scene.model_window import SceneModelWindow

ACT = {a: i for i, a in enumerate(D.ACTIONS)}
APPROACH = ACT["APPROACH"]


def roll_approach(model, va, rows, dev, steps):
    """Roll APPROACH on the target (slot 0) from the scene of each row. Returns the target's predicted distance after each step [B, steps],
    the first step at which the model predicts contact (steps + 1: never), and whether the target was predicted gone first."""
    return roll_batch(model, to_batch(va, rows, dev), dev, steps)


def roll_batch(model, b, dev, steps):
    """The same for a prepared batch `b` (see ml.scene.model.to_batch) whose target is slot 0."""
    typ, dist, sin, cos, contact, alive, h = b["typ"], b["dist"].clone(), b["sin"].clone(), b["cos"].clone(), b["contact"].clone(), b["mask"].clone(), b["h"].clone()
    is_self = typ == D.SELF
    B, S = typ.shape
    is_t = torch.zeros(B, S, dtype=torch.bool, device=dev)
    is_t[:, 0] = True
    prev_a, prev_d = b["prev_action"].clone(), b["prev_dh"].clone()
    act = torch.full((B,), APPROACH, device=dev)
    traj = torch.zeros(B, steps, device=dev)
    k_hat = torch.full((B,), steps + 1, device=dev)
    gone = torch.zeros(B, dtype=torch.bool, device=dev)
    for j in range(steps):
        feat = featurise(typ, dist, sin, cos, contact, alive)
        with torch.no_grad():
            o = model(feat, alive, is_t & alive, act, h, prev_a, prev_d)
        dist = torch.where(is_self, dist, (dist + D.VISION * o["geo"][..., 0]).clamp(min=0))
        sin = torch.where(is_self, sin, sin + o["geo"][..., 1])
        cos = torch.where(is_self, cos, cos + o["geo"][..., 2])
        norm = torch.sqrt(sin ** 2 + cos ** 2).clamp(min=1e-6)
        sin, cos = torch.where(is_self, sin, sin / norm), torch.where(is_self, cos, cos / norm)
        contact = torch.where(is_self, contact, torch.sigmoid(o["contact"]) > 0.5)
        alive = alive & (is_self | (torch.sigmoid(o["present"]) > 0.5))
        h = h + o["dh"]
        prev_a, prev_d = push_history(prev_a, prev_d, act, o["dh"])
        traj[:, j] = dist[:, 0]
        open_ = (k_hat == steps + 1) & ~gone
        gone |= open_ & ~alive[:, 0]
        k_hat = torch.where(open_ & alive[:, 0] & contact[:, 0], torch.full_like(k_hat, j + 1), k_hat)
    return traj.cpu().numpy(), k_hat.cpu().numpy(), gone.cpu().numpy()


def same_run(va, i, j):
    return va["creature"][i] == va["creature"][j] and va["trial_id"][i] == va["trial_id"][j] and va["cycle"][j] == va["cycle"][i] + (j - i)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--ckpt", default="ml/checkpoints/a6_scene_v3/scene_model.pt")
    ap.add_argument("--data", default="ml/data_prepared_a6_scene")
    ap.add_argument("--json", default=None)
    args = ap.parse_args()
    dev = "mps" if torch.backends.mps.is_available() else "cpu"
    ck = torch.load(args.ckpt, map_location=dev)
    M.USE_WINDOW = bool(ck.get("window", False))
    model = (SceneModelWindow() if ck.get("window", False) else SceneModel(history=ck.get("history", False))).to(dev)
    model.load_state_dict(ck["state"], strict=False)
    model.eval()
    tr = dict(np.load(f"{args.data}/train.npz"))
    va = dict(np.load(f"{args.data}/val.npz"))
    N = len(va["action"])

    # constant step: mean one-step reduction of the target's distance over train APPROACH rows that stay in the scene and are far from contact
    a_rows = (tr["action"] == APPROACH) & tr["n_present"][:, 0] & (tr["dist"][:, 0] > 30)
    step = float((tr["dist"][a_rows, 0] - tr["n_dist"][a_rows, 0]).mean())
    print(f"constant approach step (train mean one-step reduction): {step:.2f} units")
    out = {"constant_step": step}

    # ---- A. runs of consecutive APPROACH on the same target
    is_app = (va["action"] == APPROACH)
    run_len = np.zeros(N, dtype=np.int32)
    for i in range(N - 1, -1, -1):
        if is_app[i]:
            nxt = i + 1
            run_len[i] = 1 + (run_len[nxt] if nxt < N and is_app[nxt] and va["tkey"][nxt] == va["tkey"][i] and same_run(va, i, nxt) else 0)
    out["run_counts"] = {str(L): int((run_len >= L).sum()) for L in (1, 2, 3, 4, 5, 6, 8, 10)}
    print("APPROACH runs on the same target, at least L long (count of starting rows, any position in a run):", out["run_counts"])
    # only starts of a run, long enough to compare
    starts = np.nonzero((run_len >= 4) & ~np.r_[False, (is_app[:-1] & (va["tkey"][1:] == va["tkey"][:-1]) & (va["cycle"][1:] == va["cycle"][:-1] + 1) & (va["creature"][1:] == va["creature"][:-1]))] & (va["dist"][:, 0] > 20))[0]
    out["runs_ge4_starts"] = int(len(starts))
    A = {}
    if len(starts):
        steps = int(min(run_len[starts].max(), 10))
        traj, _, gone = roll_approach(model, va, starts, dev, steps)
        for j in range(1, steps + 1):
            idx = starts[run_len[starts] > j - 1 + 0]
            ok = run_len[starts] >= j + 1  # need the real distance at the cycle start + j, a row of the same run
            if ok.sum() < 30:
                break
            real = va["dist"][starts[ok] + j, 0]
            d0 = va["dist"][starts[ok], 0]
            pred = traj[ok, j - 1]
            A[j] = dict(n=int(ok.sum()), model_mae=float(np.abs(pred - real).mean()), copy_mae=float(np.abs(d0 - real).mean()),
                        constant_step_mae=float(np.abs(np.maximum(d0 - j * step, 0) - real).mean()), mean_real_reduction=float((d0 - real).mean()),
                        mean_pred_reduction=float((d0 - pred).mean()))
        out["A_runs"] = A
        for j, v in A.items():
            print(f"A step {j}: n={v['n']:>5}  model MAE {v['model_mae']:.2f}  nothing changes {v['copy_mae']:.2f}  constant step {v['constant_step_mae']:.2f}  | mean reduction real {v['mean_real_reduction']:.1f} model {v['mean_pred_reduction']:.1f}")

    # ---- B. from an APPROACH at distance 30-150 to contact with the same target
    cand = np.nonzero(is_app & (va["dist"][:, 0] >= 30) & (va["dist"][:, 0] <= 150) & ~va["contact"][:, 0])[0]
    real_steps, real_cycles, rows_ok = [], [], []
    for i in cand:
        n_app = 0
        reached = False
        for k in range(1, 61):
            j = i + k
            if j >= N or not same_run(va, i, j):
                break
            m = va["key"][j] == va["tkey"][i]
            if not (m & va["mask"][j]).any():
                break
            s = int(np.argmax(m))
            if va["contact"][j, s]:
                reached = True
                break
            if va["action"][j] == APPROACH and va["tkey"][j] == va["tkey"][i]:
                n_app += 1
        if reached:
            real_steps.append(n_app + 1)   # the APPROACH at i counts
            real_cycles.append(k)
            rows_ok.append(i)
    rows_ok = np.array(rows_ok)
    real_steps, real_cycles = np.array(real_steps), np.array(real_cycles)
    out["B_n"] = int(len(rows_ok))
    print(f"B: {len(cand)} candidate APPROACH decisions at distance 30-150, {len(rows_ok)} reach contact with the same target within 60 cycles")
    if len(rows_ok):
        sub = rows_ok if len(rows_ok) <= 20000 else rows_ok[np.random.default_rng(0).choice(len(rows_ok), 20000, replace=False)]
        keep = np.isin(rows_ok, sub)
        traj, k_hat, gone = roll_approach(model, va, rows_ok[keep], dev, 40)
        rs, rc = real_steps[keep], real_cycles[keep]
        d0 = va["dist"][rows_ok[keep], 0]
        base = np.ceil(d0 / step)
        reached = k_hat <= 40
        out["B"] = dict(n=int(keep.sum()), model_reaches_contact=float(reached.mean()), model_target_gone=float(gone.mean()),
                        real_steps_median=float(np.median(rs)), real_cycles_median=float(np.median(rc)),
                        model_steps_median=float(np.median(k_hat[reached])) if reached.any() else None,
                        baseline_steps_median=float(np.median(base)),
                        model_corr_steps=float(np.corrcoef(k_hat[reached], rs[reached])[0, 1]) if reached.sum() > 10 else None,
                        baseline_corr_steps=float(np.corrcoef(base, rs)[0, 1]),
                        model_corr_cycles=float(np.corrcoef(k_hat[reached], rc[reached])[0, 1]) if reached.sum() > 10 else None,
                        baseline_corr_cycles=float(np.corrcoef(base, rc)[0, 1]),
                        model_mae_steps=float(np.abs(k_hat[reached] - rs[reached]).mean()) if reached.any() else None,
                        baseline_mae_steps=float(np.abs(base - rs).mean()))
        for L, (lo, hi) in {"30-60": (30, 60), "60-100": (60, 100), "100-150": (100, 150)}.items():
            m = (d0 >= lo) & (d0 < hi)
            if m.sum() > 20:
                out["B"][f"distance_{L}"] = dict(n=int(m.sum()), real_steps_median=float(np.median(rs[m])), real_cycles_median=float(np.median(rc[m])),
                                                  model_steps_median=float(np.median(k_hat[m & reached])) if (m & reached).any() else None,
                                                  baseline_steps_median=float(np.median(base[m])), model_reaches=float(reached[m].mean()))
        print(json.dumps(out["B"], indent=1))
        out["B_points"] = dict(real_steps=rs[:5000].tolist(), model_steps=k_hat[:5000].tolist(), d0=d0[:5000].tolist(), base=base[:5000].tolist(), reached=reached[:5000].tolist())
    if args.json:
        json.dump(out, open(args.json, "w"), indent=1)


if __name__ == "__main__":
    main()
