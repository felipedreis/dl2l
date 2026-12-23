"""Whole-scene transitions for the planner's world model (docs/plans/jepa-worldmodel-design.md, section 5).

One row per decision cycle of a creature: the scene (up to S object slots, the target first), the drives h, the action and its target,
and what the next cycle showed: for every slot whether the object is still a candidate, its distance, bearing and contact, plus the change of h.
Built from the a6_collect tables `decision_percepts` (the candidate set per cycle) and `decision_steps` (drives, action, target)."""
from __future__ import annotations

import numpy as np
import pandas as pd

S = 12
TYPES = ["RED_APPLE", "GREEN_APPLE", "GRAY_APPLE", "CACTUS", "ALOE", "self"]
SELF = TYPES.index("self")
ACTIONS = ["APPROACH", "AVOID", "EAT", "ESCAPE", "OBSERVE", "SLEEP", "WANDER"]
DRIVES = ["hunger", "sleep", "pain", "tedium"]
VISION = 150.0


def build_trial(root: str, density: str, trial: int, max_slots: int = S, window: int = 0) -> dict[str, np.ndarray]:
    """Transitions of one trial. A row needs a decision at cycle + 1 for the same creature (the last cycle of a life is dropped)."""
    base = f"{root}/{density}/trial_{trial}"
    steps = pd.read_parquet(f"{base}/decision_steps.parquet",
                            columns=["creature_key", "cycle", "action", "target_key"] + [f"h_{d}" for d in DRIVES])
    per = pd.read_parquet(f"{base}/decision_percepts.parquet",
                          columns=["creature_key", "cycle", "rank", "object_key", "object_type", "distance", "angle", "contact"])
    return build_from_frames(steps, per, max_slots, tag=(density, trial), window=window)


def build_from_frames(steps: pd.DataFrame, per: pd.DataFrame, max_slots: int = S, tag=("", 0), window: int = 0) -> dict[str, np.ndarray]:
    per = per.drop_duplicates(["creature_key", "cycle", "object_key"])
    steps = steps.sort_values(["creature_key", "cycle"]).reset_index(drop=True)
    g = steps.groupby("creature_key")
    # history the creature has at cycle t: its previous act and how its drives moved into t (zeros / -1 when cycle t-1 is not on record)
    steps["prev_cycle"] = g["cycle"].shift(1)
    steps["prev_action"] = g["action"].shift(1)
    for d in DRIVES:
        steps[f"p_h_{d}"] = g[f"h_{d}"].shift(1)
    steps["next_cycle"] = g["cycle"].shift(-1)
    for d in DRIVES:
        steps[f"n_h_{d}"] = g[f"h_{d}"].shift(-1)
    valid = (steps["next_cycle"] == steps["cycle"] + 1).to_numpy()
    if window:
        # the last `window` cycles of the creature's own record: token l (l = 1 is the previous cycle) = the act at t-l and how the drives
        # moved during that cycle, h_{t-l+1} - h_{t-l}; act -1 / zeros where the record does not reach back (start of life)
        A = steps["action"].map({a: i for i, a in enumerate(ACTIONS)}).to_numpy().astype(np.int8)
        Hh = steps[[f"h_{d}" for d in DRIVES]].to_numpy(dtype=np.float64)
        cr, cyc = steps["creature_key"].to_numpy(), steps["cycle"].to_numpy()
        M = len(steps)
        hist_action_full = np.full((M, window), -1, dtype=np.int8)
        hist_dh_full = np.zeros((M, window, len(DRIVES)), dtype=np.float32)
        base = np.arange(M)
        for lag in range(1, window + 1):
            j = base - lag
            ok = j >= 0
            jj = np.where(ok, j, 0)
            ok &= (cr[jj] == cr) & (cyc[jj] == cyc - lag)
            hist_action_full[:, lag - 1] = np.where(ok, A[jj], -1)
            hist_dh_full[:, lag - 1] = np.where(ok[:, None], Hh[np.minimum(jj + 1, M - 1)] - Hh[jj], 0.0)
    steps = steps[valid].reset_index(drop=True)
    steps["n"] = np.arange(len(steps))
    N = len(steps)

    cur = per.merge(steps[["creature_key", "cycle", "n", "target_key"]], on=["creature_key", "cycle"], how="inner")
    cur["is_target"] = cur["object_key"] == cur["target_key"]
    cur = cur.sort_values(["n", "is_target", "rank"], ascending=[True, False, True])
    cur["slot"] = cur.groupby("n").cumcount()
    cur = cur[cur["slot"] < max_slots]

    nxt = per[["creature_key", "cycle", "object_key", "distance", "angle", "contact"]].copy()
    nxt["cycle"] = nxt["cycle"] - 1
    nxt = nxt.rename(columns={"distance": "n_distance", "angle": "n_angle", "contact": "n_contact"})
    cur = cur.merge(nxt, on=["creature_key", "cycle", "object_key"], how="left")

    n = cur["n"].to_numpy()
    k = cur["slot"].to_numpy()
    out: dict[str, np.ndarray] = {}

    def slots(values, dtype, fill=0):
        a = np.full((N, max_slots), fill, dtype=dtype)
        a[n, k] = values
        return a

    typ = cur["object_type"].map({t: i for i, t in enumerate(TYPES)}).to_numpy()
    is_self = typ == SELF
    ang = cur["angle"].to_numpy(dtype=np.float64)
    nang = cur["n_angle"].to_numpy(dtype=np.float64)
    present = cur["n_distance"].notna().to_numpy() | is_self
    out["typ"] = slots(typ, np.int8, -1)
    out["mask"] = slots(True, bool, False)
    out["key"] = slots(cur["object_key"].to_numpy(), np.int64, -1)
    out["dist"] = slots(np.where(is_self, 0.0, cur["distance"].to_numpy()), np.float32)
    out["sin"] = slots(np.where(is_self, 0.0, np.sin(ang)), np.float32)
    out["cos"] = slots(np.where(is_self, 0.0, np.cos(ang)), np.float32)
    out["contact"] = slots(cur["contact"].to_numpy(dtype=bool), bool, False)
    out["n_present"] = slots(present, bool, False)
    out["n_dist"] = slots(np.where(is_self | ~present, 0.0, cur["n_distance"].fillna(0).to_numpy()), np.float32)
    out["n_sin"] = slots(np.where(is_self | ~present, 0.0, np.sin(np.nan_to_num(nang))), np.float32)
    out["n_cos"] = slots(np.where(is_self | ~present, 0.0, np.cos(np.nan_to_num(nang))), np.float32)
    out["n_contact"] = slots(cur["n_contact"].fillna(False).to_numpy(dtype=bool) & ~is_self, bool, False)
    out["action"] = steps["action"].map({a: i for i, a in enumerate(ACTIONS)}).to_numpy().astype(np.int8)
    out["tkey"] = steps["target_key"].to_numpy(dtype=np.int64)
    out["h"] = steps[[f"h_{d}" for d in DRIVES]].to_numpy(dtype=np.float32)
    out["dh"] = (steps[[f"n_h_{d}" for d in DRIVES]].to_numpy() - steps[[f"h_{d}" for d in DRIVES]].to_numpy()).astype(np.float32)
    has_prev = (steps["prev_cycle"] == steps["cycle"] - 1).to_numpy()
    pa = steps["prev_action"].map({a: i for i, a in enumerate(ACTIONS)}).fillna(-1).to_numpy().astype(np.int8)
    out["prev_action"] = np.where(has_prev, pa, -1).astype(np.int8)
    ph = steps[[f"p_h_{d}" for d in DRIVES]].to_numpy(dtype=np.float64)
    out["prev_dh"] = np.where(has_prev[:, None], steps[[f"h_{d}" for d in DRIVES]].to_numpy() - ph, 0.0).astype(np.float32)
    if window:
        out["hist_action"] = hist_action_full[valid]
        out["hist_dh"] = hist_dh_full[valid]
    out["cycle"] = steps["cycle"].to_numpy(dtype=np.int64)
    out["creature"] = steps["creature_key"].to_numpy(dtype=np.int64)
    out["trial_id"] = np.full(N, hash(tag) % (2 ** 31), dtype=np.int64)
    return out


def concat(parts: list[dict[str, np.ndarray]]) -> dict[str, np.ndarray]:
    return {k: np.concatenate([p[k] for p in parts]) for k in parts[0]}


def load_split(root: str, trials: list[int], densities=("dense", "mid", "sparse"), window: int = 0) -> dict[str, np.ndarray]:
    return concat([build_trial(root, d, t, window=window) for d in densities for t in trials])


def subsample(d: dict[str, np.ndarray], n: int, seed: int = 0) -> dict[str, np.ndarray]:
    if n >= len(d["action"]):
        return d
    idx = np.sort(np.random.default_rng(seed).choice(len(d["action"]), n, replace=False))
    return {k: v[idx] for k, v in d.items()}


def afforded(typ: np.ndarray, contact: np.ndarray) -> np.ndarray:
    """[..., len(ACTIONS)] bool: the actions FullAppraisal.actionsForPerception affords for an object of type `typ` (orexin off).
    self: SLEEP, WANDER. At distance: APPROACH, AVOID, SLEEP, OBSERVE, WANDER. At contact: EAT, AVOID, ESCAPE for cactus else SLEEP, WANDER."""
    shape = typ.shape + (len(ACTIONS),)
    out = np.zeros(shape, dtype=bool)
    ai = {a: i for i, a in enumerate(ACTIONS)}
    is_self = typ == SELF
    cactus = typ == TYPES.index("CACTUS")
    far = ~is_self & ~contact
    near = ~is_self & contact
    for a in ("SLEEP", "WANDER"):
        out[..., ai[a]] |= is_self
    for a in ("APPROACH", "AVOID", "SLEEP", "OBSERVE", "WANDER"):
        out[..., ai[a]] |= far
    for a in ("EAT", "AVOID", "WANDER"):
        out[..., ai[a]] |= near
    out[..., ai["ESCAPE"]] |= near & cactus
    out[..., ai["SLEEP"]] |= near & ~cactus
    return out
