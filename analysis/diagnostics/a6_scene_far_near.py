"""Far vs near food (docs/plans/jepa-worldmodel-design.md, decision 3): when two food objects are in view, does the model's value rank them the way the
creature went for them?

Value of going for a food object, from the model alone: V = gamma^k * E, with
  k = the number of APPROACH steps the model needs to predict contact with that object (APPROACH rolled forward on it),
  E = the hunger the model predicts EAT removes at contact on that object, given the creature's drives and recent past,
  gamma = 2^(-1/5), the discount the episodic controller uses.
Compared with which of the two the creature actually ate first (within 60 cycles). Baselines: the nearer object; the more nutritious type (green over
red, nearer on a tie); a hand-built formula (type value x gamma^(distance / 4.5)).
Run: ml/.venv/bin/python -m analysis.diagnostics.a6_scene_far_near --ckpt ml/checkpoints/a6_scene_v4/scene_model.pt --data ml/data_prepared_a6_scene_w24 [--json out.json]"""
import argparse
import json

import numpy as np
import torch

import ml.scene.model as M
from analysis.diagnostics.a6_scene_far_object import roll_batch
from ml.scene import data as D
from ml.scene.model import SceneModel, featurise, to_batch
from ml.scene.model_window import SceneModelWindow

ACT = {a: i for i, a in enumerate(D.ACTIONS)}
EAT, FOOD = ACT["EAT"], [0, 1]
GAMMA = 2 ** (-1 / 5)
TYPE_VALUE = {0: 0.078, 1: 0.158}   # RED, GREEN: what an EAT removes (from the validation contact table)
STEP = 4.5


def swap_target(b, slot):
    """Copy of the batch with the object in `slot` moved to index 0 and made the target."""
    out = {k: v.clone() for k, v in b.items()}
    idx = torch.arange(len(slot), device=slot.device)
    for k in ("typ", "mask", "key", "dist", "sin", "cos", "contact", "n_present", "n_dist", "n_sin", "n_cos", "n_contact"):
        a0, ai = out[k][:, 0].clone(), out[k][idx, slot].clone()
        out[k][:, 0], out[k][idx, slot] = ai, a0
    out["is_target"] = torch.zeros_like(out["mask"])
    out["is_target"][:, 0] = True
    return out


def values(model, b, slot, dev):
    """(k, E) for the object in `slot` of each row of batch b."""
    s = swap_target(b, slot)
    _, k_hat, gone = roll_batch(model, s, dev, 40)
    c = {k: v.clone() for k, v in s.items()}
    c["dist"][:, 0] = 0.0
    c["contact"][:, 0] = True
    feat = featurise(c["typ"], c["dist"], c["sin"], c["cos"], c["contact"], c["mask"])
    with torch.no_grad():
        o = model(feat, c["mask"], c["is_target"], torch.full_like(c["action"], EAT), c["h"], c["prev_action"], c["prev_dh"])
    return k_hat, (-o["dh"][:, 0]).clamp(min=0).cpu().numpy(), gone


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--ckpt", default="ml/checkpoints/a6_scene_v4/scene_model.pt")
    ap.add_argument("--data", default="ml/data_prepared_a6_scene_w24")
    ap.add_argument("--split", default="val")
    ap.add_argument("--json", default=None)
    args = ap.parse_args()
    dev = "mps" if torch.backends.mps.is_available() else "cpu"
    ck = torch.load(args.ckpt, map_location=dev)
    M.USE_WINDOW = bool(ck.get("window", False))
    model = (SceneModelWindow() if ck.get("window", False) else SceneModel(history=ck.get("history", False))).to(dev)
    model.load_state_dict(ck["state"], strict=False)
    model.eval()
    va = dict(np.load(f"{args.data}/{args.split}.npz"))
    N = len(va["action"])

    # candidate decisions: two food objects in view, at distance 20-150, not in contact
    ok = va["mask"] & np.isin(va["typ"], FOOD) & ~va["contact"] & (va["dist"] >= 20) & (va["dist"] <= 150)
    rows, A, B_, win = [], [], [], []
    for i in np.nonzero(ok.sum(1) >= 2)[0]:
        sl = np.nonzero(ok[i])[0][:2]
        ka, kb = va["key"][i, sl[0]], va["key"][i, sl[1]]
        winner = None
        for k in range(1, 61):
            j = i + k
            if j >= N or va["creature"][j] != va["creature"][i] or va["trial_id"][j] != va["trial_id"][i] or va["cycle"][j] != va["cycle"][i] + k:
                break
            if va["action"][j] == EAT and va["tkey"][j] in (ka, kb) and va["contact"][j, 0]:
                winner = 0 if va["tkey"][j] == ka else 1
                break
        if winner is not None:
            rows.append(i); A.append(sl[0]); B_.append(sl[1]); win.append(winner)
    rows, A, B_, win = map(np.array, (rows, A, B_, win))
    print(f"pairs of food objects in view with one eaten first within 60 cycles: {len(rows)}")
    if len(rows) > 20000:
        keep = np.sort(np.random.default_rng(0).choice(len(rows), 20000, replace=False))
        rows, A, B_, win = rows[keep], A[keep], B_[keep], win[keep]
    kA, eA, kB, eB = [], [], [], []
    for s in range(0, len(rows), 2048):
        idx = rows[s:s + 2048]
        b = to_batch(va, idx, dev)
        sa = torch.as_tensor(A[s:s + 2048], device=dev)
        sb = torch.as_tensor(B_[s:s + 2048], device=dev)
        k1, e1, _ = values(model, b, sa, dev)
        k2, e2, _ = values(model, b, sb, dev)
        kA.append(k1); eA.append(e1); kB.append(k2); eB.append(e2)
    kA, eA, kB, eB = (np.concatenate(x) for x in (kA, eA, kB, eB))
    r = np.arange(len(rows))
    dA, dB = va["dist"][rows, A], va["dist"][rows, B_]
    tA, tB = va["typ"][rows, A].astype(int), va["typ"][rows, B_].astype(int)
    VA, VB = GAMMA ** kA * eA, GAMMA ** kB * eB
    pick_model = (VB > VA).astype(int)
    pick_near = (dB < dA).astype(int)
    vta, vtb = np.array([TYPE_VALUE[t] for t in tA]), np.array([TYPE_VALUE[t] for t in tB])
    pick_type = np.where(vta != vtb, (vtb > vta).astype(int), pick_near)
    HA, HB = vta * GAMMA ** (dA / STEP), vtb * GAMMA ** (dB / STEP)
    pick_hand = (HB > HA).astype(int)
    tie_model = VA == VB
    out = {"pairs": int(len(rows)), "model_ties": float(tie_model.mean())}
    acc = lambda p, m=slice(None): float((p[m] == win[m]).mean())
    kinds = {"all pairs": np.ones(len(rows), bool),
             "same type, different distance (gap > 10)": (tA == tB) & (np.abs(dA - dB) > 10),
             "different type, the more nutritious one is nearer": (tA != tB) & (np.where(vta > vtb, dA < dB, dB < dA)),
             "different type, the more nutritious one is farther": (tA != tB) & (np.where(vta > vtb, dA > dB, dB > dA))}
    print(f"{'pairs':55s} {'n':>6s} {'model':>7s} {'nearer':>7s} {'type':>7s} {'hand':>7s}  (share of pairs where the creature ate the first-listed object: {win.mean() * 0 + (win == 0).mean():.2f})")
    out["kinds"] = {}
    for name, m in kinds.items():
        if m.sum() < 30:
            continue
        out["kinds"][name] = dict(n=int(m.sum()), model=acc(pick_model, m), nearer=acc(pick_near, m), type_first=acc(pick_type, m), hand=acc(pick_hand, m))
        v = out["kinds"][name]
        print(f"{name:55s} {v['n']:>6d} {v['model']:>7.3f} {v['nearer']:>7.3f} {v['type_first']:>7.3f} {v['hand']:>7.3f}")
    out["median_k"] = dict(near=float(np.median(np.minimum(kA, kB))), far=float(np.median(np.maximum(kA, kB))))
    print("median approach steps to contact: nearer object", out["median_k"]["near"], "| farther object", out["median_k"]["far"])
    if args.json:
        json.dump(out, open(args.json, "w"), indent=1)


if __name__ == "__main__":
    main()
