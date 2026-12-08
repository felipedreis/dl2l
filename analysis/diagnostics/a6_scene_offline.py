"""Offline check of the scene world model (docs/plans/jepa-worldmodel-design.md, section 5) on validation trial 7.

Run: ml/.venv/bin/python -m analysis.diagnostics.a6_scene_offline [--ckpt ml/checkpoints/a6_scene/scene_model.pt] [--json out.json]

Baselines: copy-last-state (nothing changes; every slot stays) and tables fitted on the train transitions: P(present) and P(contact) by
(action, is_target, type, contact) and mean change of h by (action, target type, target contact).

No pass/fail rule: the report puts the model next to both baselines for each question and states the reading in words (decided with the researcher, 2026-12-07).
"""
import argparse
import json

import numpy as np
import torch
from sklearn.metrics import roc_auc_score

from ml.scene import data as D
import ml.scene.model as M
from ml.scene.model import SceneModel, featurise, push_history, to_batch
from ml.scene.model_window import SceneModelWindow

ACT = {a: i for i, a in enumerate(D.ACTIONS)}
FOOD = [D.TYPES.index("RED_APPLE"), D.TYPES.index("GREEN_APPLE")]


def predict(model, d, idx, dev):
    with torch.no_grad():
        b = to_batch(d, idx, dev)
        feat = featurise(b["typ"], b["dist"], b["sin"], b["cos"], b["contact"], b["mask"])
        out = model(feat, b["mask"], b["is_target"], b["action"], b["h"], b["prev_action"], b["prev_dh"])
    return b, {k: v.cpu().numpy() for k, v in out.items()}


def tables(tr):
    """Train-fitted baselines."""
    mask = tr["mask"] & (tr["typ"] != D.SELF)
    n = len(tr["action"])
    act = np.repeat(tr["action"][:, None], D.S, 1)
    is_t = (tr["key"] == tr["tkey"][:, None]) & tr["mask"]
    key = (act.astype(np.int64) * 2 + is_t) * 16 + (tr["typ"].astype(np.int64) + 1)
    key = key * 2 + tr["contact"]
    pres, con, cnt = {}, {}, {}
    k = key[mask]
    u, inv = np.unique(k, return_inverse=True)
    pres_rate = np.bincount(inv, weights=tr["n_present"][mask].astype(float)) / np.bincount(inv)
    gm = mask & tr["n_present"]
    kk = key[gm]
    u2, inv2 = np.unique(kk, return_inverse=True)
    con_rate = np.bincount(inv2, weights=tr["n_contact"][gm].astype(float)) / np.bincount(inv2)
    # change of h by (action, target type, target contact)
    ti = np.argmax(is_t, 1)
    r = np.arange(n)
    hkey = (tr["action"].astype(np.int64) * 16 + tr["typ"][r, ti].astype(np.int64) + 1) * 2 + tr["contact"][r, ti]
    uh, invh = np.unique(hkey, return_inverse=True)
    dh_mean = np.stack([np.bincount(invh, weights=tr["dh"][:, j]) / np.bincount(invh) for j in range(4)], 1)
    return dict(pres=(u, pres_rate), con=(u2, con_rate), dh=(uh, dh_mean), prior_pres=tr["n_present"][mask].mean(),
                prior_con=tr["n_contact"][gm].mean())


def lookup(tab, keys, default):
    u, vals = tab
    pos = np.searchsorted(u, keys)
    pos = np.clip(pos, 0, len(u) - 1)
    hit = u[pos] == keys
    out = np.full(keys.shape + vals.shape[1:], default, dtype=float)
    out[hit] = vals[pos[hit]]
    return out


def keys_of(d, idx):
    act = np.repeat(d["action"][idx][:, None], D.S, 1)
    is_t = (d["key"][idx] == d["tkey"][idx][:, None]) & d["mask"][idx]
    typ = d["typ"][idx].astype(np.int64)
    contact = d["contact"][idx]
    key = ((act.astype(np.int64) * 2 + is_t) * 16 + (typ + 1)) * 2 + contact
    r = np.arange(len(idx))
    ti = np.argmax(is_t, 1)
    hkey = (d["action"][idx].astype(np.int64) * 16 + typ[r, ti] + 1) * 2 + contact[r, ti]
    return key, hkey, is_t


def one_step(model, tr_tab, va, dev, n_rows=None):
    N = len(va["action"]) if n_rows is None else n_rows
    res = {k: [] for k in ("m_present", "t_present", "tab_present", "m_dist", "c_dist", "t_dist", "m_ang", "c_ang", "t_ang", "m_contact", "t_contact",
                           "tab_contact", "c_contact", "is_target", "action", "typ", "dh_m", "dh_t", "dh_tab", "dh_act", "dh_prev", "near")}
    for s in range(0, N, 8192):
        idx = np.arange(s, min(s + 8192, N))
        b, out = predict(model, va, idx, dev)
        key, hkey, is_t = keys_of(va, idx)
        mask = va["mask"][idx] & (va["typ"][idx] != D.SELF)
        pres = va["n_present"][idx]
        gm = mask & pres
        res["m_present"].append(1 / (1 + np.exp(-out["present"][mask])))
        res["t_present"].append(pres[mask])
        res["tab_present"].append(lookup(tr_tab["pres"], key[mask], tr_tab["prior_pres"]))
        d0 = va["dist"][idx]
        res["m_dist"].append((d0 + D.VISION * out["geo"][..., 0])[gm])
        res["c_dist"].append(d0[gm])
        res["t_dist"].append(va["n_dist"][idx][gm])
        ang = lambda s_, c_: np.degrees(np.arctan2(s_, c_))
        res["m_ang"].append(ang(va["sin"][idx] + out["geo"][..., 1], va["cos"][idx] + out["geo"][..., 2])[gm])
        res["c_ang"].append(ang(va["sin"][idx], va["cos"][idx])[gm])
        res["t_ang"].append(ang(va["n_sin"][idx], va["n_cos"][idx])[gm])
        res["m_contact"].append(1 / (1 + np.exp(-out["contact"][gm])))
        res["t_contact"].append(va["n_contact"][idx][gm])
        res["tab_contact"].append(lookup(tr_tab["con"], key[gm], tr_tab["prior_con"]))
        res["c_contact"].append(va["contact"][idx][gm])
        res["is_target"].append(is_t[gm])
        res["action"].append(np.repeat(va["action"][idx][:, None], D.S, 1)[gm])
        res["typ"].append(va["typ"][idx][gm])
        res["near"].append(va["n_dist"][idx][gm] < D.VISION)
        res["dh_m"].append(out["dh"])
        res["dh_t"].append(va["dh"][idx])
        res["dh_tab"].append(lookup(tr_tab["dh"], hkey, 0.0))
        res["dh_act"].append(va["action"][idx])
        res["dh_prev"].append(va["prev_action"][idx])
        # presence rows are over `mask` and geometry rows over `gm`: keep separate arrays, concatenated below
    out = {k: np.concatenate(v) for k, v in res.items()}
    return out


def angdiff(a, b):
    return np.abs((a - b + 180) % 360 - 180)


def report_one_step(r):
    m = {}
    tgt = r["is_target"]
    moving = np.isin(r["action"], [ACT["APPROACH"], ACT["AVOID"], ACT["ESCAPE"]])
    near_t = r["near"] & (r["t_dist"] < D.VISION)

    def rows(mask):
        return dict(model_mae=float(np.abs(r["m_dist"][mask] - r["t_dist"][mask]).mean()), copy_mae=float(np.abs(r["c_dist"][mask] - r["t_dist"][mask]).mean()),
                    model_ang=float(angdiff(r["m_ang"][mask], r["t_ang"][mask]).mean()), copy_ang=float(angdiff(r["c_ang"][mask], r["t_ang"][mask]).mean()),
                    n=int(mask.sum()))

    m["geom_target_moving_near"] = rows(tgt & moving & near_t)
    m["geom_other_slots_near"] = rows(~tgt & near_t)
    m["geom_target_nonmoving_near"] = rows(tgt & ~moving & near_t)
    for a in ("APPROACH", "AVOID", "ESCAPE", "WANDER", "OBSERVE", "SLEEP", "EAT"):
        mk = tgt & (r["action"] == ACT[a]) & near_t
        if mk.sum() > 50:
            m[f"geom_target_{a}"] = rows(mk)
    return m


def rollouts(model, tab, va, dev, n_rows=100_000, steps=3, seed=0):
    """Chain the model for `steps` cycles with the actions and targets the creature actually took, on rows with `steps` consecutive transitions.
    The predicted scene only shrinks (an object predicted gone stays gone; new objects are never added). Per step k: geometry error on slots
    present in both scenes (distance < 150), presence accuracy, the error of the cumulative change of h, and the agreement (Jaccard) of the
    afforded (object, action) sets of the predicted and the actual scene, against copy-last-state."""
    N = len(va["action"])
    ok = np.ones(N, dtype=bool)
    for j in range(1, steps):
        okj = np.zeros(N, dtype=bool)
        okj[:-j] = (va["creature"][j:] == va["creature"][:-j]) & (va["trial_id"][j:] == va["trial_id"][:-j]) & (va["cycle"][j:] == va["cycle"][:-j] + j)
        ok &= okj
    rows = np.nonzero(ok)[0]
    rows = np.sort(np.random.default_rng(seed).choice(rows, min(n_rows, len(rows)), replace=False))
    acc = {k: [] for k in range(1, steps + 1)}
    for s in range(0, len(rows), 4096):
        idx = rows[s:s + 4096]
        b0 = to_batch(va, idx, dev)
        typ, dist, sin, cos, contact, alive, key, h = b0["typ"], b0["dist"].clone(), b0["sin"].clone(), b0["cos"].clone(), b0["contact"].clone(), b0["mask"].clone(), b0["key"], b0["h"].clone()
        is_self = typ == D.SELF
        d0, s0, c0, ct0, m0 = dist.clone(), sin.clone(), cos.clone(), contact.clone(), b0["mask"].clone()
        valid = torch.ones(len(idx), dtype=torch.bool, device=dev)
        h0 = h.clone()
        prev_a, prev_d = b0["prev_action"].clone(), b0["prev_dh"].clone()
        table_cum = np.zeros((len(idx), 4))
        for j in range(steps):
            rj = to_batch(va, idx + j, dev)
            tkey = torch.as_tensor(va["tkey"][idx + j], device=dev)
            is_t = (key == tkey.unsqueeze(1)) & alive
            valid &= is_t.any(1)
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
            # truth at cycle c + j + 1 for the initial slots, from the n_* arrays of row n + j
            eq = (key.unsqueeze(2) == rj["key"].unsqueeze(1)) & rj["mask"].unsqueeze(1)
            has = eq.any(2)
            pos = eq.float().argmax(2)
            g = lambda x: torch.gather(x, 1, pos)
            t_present = (has & g(rj["n_present"])) | (is_self & m0)
            t_dist, t_sin, t_cos, t_contact = g(rj["n_dist"]), g(rj["n_sin"]), g(rj["n_cos"]), g(rj["n_contact"])
            # table baseline for the change of h at this step, keyed by the actual action and the actual target
            _, hkey, _ = keys_of(va, idx + j)
            table_cum += lookup(tab["dh"], hkey, 0.0)
            truth_h = (rj["h"] + rj["dh"]).cpu().numpy() - h0.cpu().numpy()
            ns = m0 & ~is_self
            both = ns & alive & t_present & (t_dist < D.VISION)
            ang = lambda a, c: torch.rad2deg(torch.atan2(a, c))
            adiff = lambda a, b: ((a - b + 180) % 360 - 180).abs()
            # affordances: only the slots of the initial scene
            aff = lambda t, c, m: D.afforded(t.cpu().numpy(), c.cpu().numpy()) & m.cpu().numpy()[..., None]
            A_t = aff(typ, t_contact, t_present)
            A_m = aff(typ, contact, alive)
            A_c = aff(typ, ct0, m0)
            def jac(A, B):
                inter = (A & B).sum((1, 2)); uni = (A | B).sum((1, 2))
                return np.where(uni > 0, inter / np.maximum(uni, 1), 1.0)
            eat = D.ACTIONS.index("EAT")
            v = valid.cpu().numpy()
            acc[j + 1].append(dict(
                valid=v,
                dist_m=(dist - t_dist).abs().cpu().numpy(), dist_c=(d0 - t_dist).abs().cpu().numpy(),
                ang_m=adiff(ang(sin, cos), ang(t_sin, t_cos)).cpu().numpy(), ang_c=adiff(ang(s0, c0), ang(t_sin, t_cos)).cpu().numpy(),
                both=both.cpu().numpy(), ns=ns.cpu().numpy(), alive=alive.cpu().numpy(), t_present=t_present.cpu().numpy(),
                h_m=(h - h0).cpu().numpy() - truth_h, h_tab=table_cum - truth_h, h_copy=-truth_h,
                jac_m=jac(A_m, A_t), jac_c=jac(A_c, A_t),
                eat_t=A_t[..., eat].any(1), eat_m=A_m[..., eat].any(1), eat_c=A_c[..., eat].any(1)))
    res = {}
    for k, parts in acc.items():
        cat = {n: np.concatenate([p[n] for p in parts]) for n in parts[0]}
        v = cat["valid"]
        both = cat["both"] & v[:, None]
        ns = cat["ns"] & v[:, None]
        res[k] = dict(
            rows=int(v.sum()), rows_total=int(len(v)),
            dist_mae_model=float(cat["dist_m"][both].mean()), dist_mae_copy=float(cat["dist_c"][both].mean()),
            ang_mae_model=float(cat["ang_m"][both].mean()), ang_mae_copy=float(cat["ang_c"][both].mean()),
            alive_acc_model=float((cat["alive"][ns] == cat["t_present"][ns]).mean()), alive_acc_copy=float(cat["t_present"][ns].mean()),
            h_mae_model=[float(np.abs(cat["h_m"][v][:, j]).mean()) for j in range(4)],
            h_mae_table=[float(np.abs(cat["h_tab"][v][:, j]).mean()) for j in range(4)],
            h_mae_copy=[float(np.abs(cat["h_copy"][v][:, j]).mean()) for j in range(4)],
            jaccard_model=float(cat["jac_m"][v].mean()), jaccard_copy=float(cat["jac_c"][v].mean()),
            eat_acc_model=float((cat["eat_m"][v] == cat["eat_t"][v]).mean()), eat_acc_copy=float((cat["eat_c"][v] == cat["eat_t"][v]).mean()),
            eat_rate_true=float(cat["eat_t"][v].mean()))
    return res


def contact_ranking(model, va, dev, n_rows=200_000, seed=0):
    """At a contact moment (the target is within reach), what does the model forecast for EAT and for AVOID on each type of object,
    and what actually happened when the creature did EAT / AVOID? Counterfactual: the action input is replaced, the scene, drives and history are as logged."""
    typ0, contact0 = va["typ"][:, 0], va["contact"][:, 0]
    rows = np.nonzero(contact0 & (typ0 != D.SELF))[0]
    rows = np.sort(np.random.default_rng(seed).choice(rows, min(n_rows, len(rows)), replace=False))
    pred = {a: np.zeros((len(rows), 4)) for a in ("EAT", "AVOID")}
    for a in pred:
        for s in range(0, len(rows), 8192):
            idx = rows[s:s + 8192]
            b = to_batch(va, idx, dev)
            act = torch.full_like(b["action"], ACT[a])
            feat = featurise(b["typ"], b["dist"], b["sin"], b["cos"], b["contact"], b["mask"])
            with torch.no_grad():
                o = model(feat, b["mask"], b["is_target"], act, b["h"], b["prev_action"], b["prev_dh"])
            pred[a][s:s + 8192] = o["dh"].cpu().numpy()
    res = {}
    for t_ in range(5):
        name = D.TYPES[t_]
        m = typ0[rows] == t_
        r_all = typ0 == t_
        entry = dict(contact_rows=int(m.sum()))
        for a in ("EAT", "AVOID"):
            actual = r_all & contact0 & (va["action"] == ACT[a])
            entry[a] = dict(n_actual=int(actual.sum()), model_hunger=float(pred[a][m, 0].mean()), actual_hunger=float(va["dh"][actual, 0].mean()) if actual.any() else None,
                            model_pain=float(pred[a][m, 2].mean()), actual_pain=float(va["dh"][actual, 2].mean()) if actual.any() else None)
        res[name] = entry
    return res


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--ckpt", default="ml/checkpoints/a6_scene/scene_model.pt")
    ap.add_argument("--data", default="ml/data_prepared_a6_scene")
    ap.add_argument("--json", default=None)
    ap.add_argument("--split", default="val", help="val (trial 7) or test (trial 8, opened once, after v3 was fixed)")
    args = ap.parse_args()
    dev = "mps" if torch.backends.mps.is_available() else "cpu"
    ck = torch.load(args.ckpt, map_location=dev)
    M.USE_WINDOW = bool(ck.get("window", False))
    model = (SceneModelWindow() if ck.get("window", False) else SceneModel(history=ck.get("history", False))).to(dev)
    model.load_state_dict(ck["state"], strict=False)  # v1 checkpoints have no geo_std (all ones)
    model.eval()
    tr = dict(np.load(f"{args.data}/train.npz"))
    va = dict(np.load(f"{args.data}/{args.split}.npz"))
    tab = tables(tr)
    print(f"validation transitions: {len(va['action']):,}")
    # ---- one step; presence arrays are over `mask`, geometry arrays over `gm`: compute presence separately for clarity
    N = len(va["action"])
    pres = {"m": [], "t": [], "tab": [], "is_t": [], "act": [], "typ": []}
    for s in range(0, N, 8192):
        idx = np.arange(s, min(s + 8192, N))
        b, out = predict(model, va, idx, dev)
        key, hkey, is_t = keys_of(va, idx)
        mask = va["mask"][idx] & (va["typ"][idx] != D.SELF)
        pres["m"].append(1 / (1 + np.exp(-out["present"][mask])))
        pres["t"].append(va["n_present"][idx][mask])
        pres["tab"].append(lookup(tab["pres"], key[mask], tab["prior_pres"]))
        pres["is_t"].append(is_t[mask])
        pres["act"].append(np.repeat(va["action"][idx][:, None], D.S, 1)[mask])
        pres["typ"].append(va["typ"][idx][mask])
    pres = {k: np.concatenate(v) for k, v in pres.items()}
    r = one_step(model, tab, va, dev)
    # geometry arrays use their own masks, so `one_step` returns geometry only for the present non-self slots
    geo_keys = ["m_dist", "c_dist", "t_dist", "m_ang", "c_ang", "t_ang", "m_contact", "t_contact", "tab_contact", "c_contact", "is_target", "action", "typ", "near"]
    G = {k: r[k] for k in geo_keys}
    out = {}
    out["geometry"] = report_one_step(G)
    # ---- presence
    eat_food = pres["is_t"] & (pres["act"] == ACT["EAT"]) & np.isin(pres["typ"], FOOD)
    out["presence"] = dict(
        auc_model=float(roc_auc_score(pres["t"], pres["m"])), auc_table=float(roc_auc_score(pres["t"], pres["tab"])),
        n=int(len(pres["t"])), base_rate=float(pres["t"].mean()),
        eat_food_n=int(eat_food.sum()), eat_food_present_rate=float(pres["t"][eat_food].mean()),
        eat_food_auc_model=float(roc_auc_score(pres["t"][eat_food], pres["m"][eat_food])) if eat_food.sum() > 50 else None,
        eat_food_auc_table=float(roc_auc_score(pres["t"][eat_food], pres["tab"][eat_food])) if eat_food.sum() > 50 else None,
        eat_food_mean_pred=float(pres["m"][eat_food].mean()))
    # ---- contact (present, non-self slots)
    out["contact"] = dict(auc_model=float(roc_auc_score(G["t_contact"], G["m_contact"])), auc_table=float(roc_auc_score(G["t_contact"], G["tab_contact"])),
                          acc_model=float(((G["m_contact"] > 0.5) == G["t_contact"]).mean()), acc_copy=float((G["c_contact"] == G["t_contact"]).mean()),
                          n=int(len(G["t_contact"])), base_rate=float(G["t_contact"].mean()))
    # ---- change of h
    dhm, dht, dhtab = r["dh_m"], r["dh_t"], r["dh_tab"]
    act = r["dh_act"]
    out["dh"] = {}
    for j, name in enumerate(D.DRIVES):
        out["dh"][name] = dict(model_mse=float(np.mean((dhm[:, j] - dht[:, j]) ** 2)),
                               table_mse=float(np.mean((dhtab[:, j] - dht[:, j]) ** 2)), copy_mse=float(np.mean(dht[:, j] ** 2)))
    out["dh_by_action"] = {}
    for a in ("EAT", "SLEEP", "WANDER", "APPROACH", "OBSERVE", "AVOID", "ESCAPE"):
        mk = act == ACT[a]
        out["dh_by_action"][a] = {d: dict(model_mae=float(np.abs(dhm[mk, j] - dht[mk, j]).mean()), table_mae=float(np.abs(dhtab[mk, j] - dht[mk, j]).mean()),
                                          copy_mae=float(np.abs(dht[mk, j]).mean()), n=int(mk.sum())) for j, d in enumerate(D.DRIVES)}
    out["rollout"] = rollouts(model, tab, va, dev)
    out["contact_ranking"] = contact_ranking(model, va, dev)
    # ---- the inertia of the drives: error right after an act whose effect spreads over the next cycles
    out["dh_after"] = {}
    for a_, d_ in (("SLEEP", "sleep"), ("EAT", "hunger"), ("EAT", "pain"), ("ESCAPE", "pain")):
        mk = r["dh_prev"] == ACT[a_]
        j = D.DRIVES.index(d_)
        out["dh_after"][f"after_{a_}_{d_}"] = dict(n=int(mk.sum()), model_mae=float(np.abs(dhm[mk, j] - dht[mk, j]).mean()),
                                                  table_mae=float(np.abs(dhtab[mk, j] - dht[mk, j]).mean()), copy_mae=float(np.abs(dht[mk, j]).mean()))
    # ---- pass rule
    g = out["geometry"]["geom_target_moving_near"]
    go = out["geometry"]["geom_other_slots_near"]
    print(json.dumps(out, indent=1))
    if args.json:
        json.dump(out, open(args.json, "w"), indent=1)


if __name__ == "__main__":
    main()
