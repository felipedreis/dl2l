"""Whole-scene transitions with one slot per OBJECT and a flag per sense (v5, v6; docs/experiments/a6_scene_v5_recipe.md, sections 2 and 3).

Since the vision fix (#141) the creature's candidate list holds one entry per sense that reports an object (SEEING, SMELLING, TOUCHING). The old
builder (`ml.scene.data`, used by v3 and v4) keeps the first entry of an object and drops the others, so it cannot tell a seen object from a
smelled one. Here the entries of an object are merged into one slot:

- flags `sees`, `smells`, `touches`: which senses report the object this cycle (all False for the self entry);
- geometry (distance, bearing) from the object's first sight or smell entry in arrival order (sight and smell agree in 99.8% of pairs); an object
  reported by touch only gets the touch placeholder (distance 0, angle 0);
- contact: True if any entry of the object says contact;
- order: the target first (the object of the entry the executed act used, `decision_steps.target_rank`), then the others in the order of their
  first entry (the logged `rank`); at most `max_slots` slots.

Labels: the object is still there if it has any entry in the next cycle's list (any sense); its next geometry and contact come from its next
slot (same merge rule) and are left out (zeros) when it is gone. Next cycle's flags are not a label.

The step-level arrays (action, drives, change of the drives, one-step history, the window of the last W cycles) are produced by the old
builder's own code (`ml.scene.data.build_from_frames` called with no percepts), so v5/v6 and v3/v4 read exactly the same history."""
from __future__ import annotations

import numpy as np
import pandas as pd

from ml.scene import data as D

SENSES = ("SEEING", "SMELLING", "TOUCHING")
FLAG_NAMES = ("sees", "smells", "touches")
STEP_COLUMNS = ["creature_key", "cycle", "action", "target_key", "target_rank"] + [f"h_{d}" for d in D.DRIVES]
PERCEPT_COLUMNS = ["creature_key", "cycle", "rank", "object_key", "object_type", "distance", "angle", "contact", "sense"]
STEP_LEVEL_KEYS = ("action", "h", "dh", "prev_action", "prev_dh", "hist_action", "hist_dh", "cycle", "creature")


def trial_tag(density: str, trial: int) -> int:
    """A deterministic id of a trial (the old builder hashes a tuple of strings, which changes between Python processes)."""
    return ("dense", "mid", "sparse").index(density) * 100 + trial


def build_trial_objects(root: str, density: str, trial: int, max_slots: int = D.S, window: int = 0) -> dict[str, np.ndarray]:
    """Transitions of one trial of an a6_collect2-style dataset (the tables must carry `target_rank` and `sense`)."""
    base = f"{root}/{density}/trial_{trial}"
    steps = pd.read_parquet(f"{base}/decision_steps.parquet", columns=STEP_COLUMNS)
    percepts = pd.read_parquet(f"{base}/decision_percepts.parquet", columns=PERCEPT_COLUMNS)
    out = build_objects_from_frames(steps, percepts, max_slots=max_slots, window=window)
    out["trial_id"] = np.full(len(out["action"]), trial_tag(density, trial), dtype=np.int64)
    return out


def merge_entries_per_object(percepts: pd.DataFrame) -> pd.DataFrame:
    """One row per (creature, cycle, object): first rank, type, the three sense flags, contact of any entry, geometry of the first sight or
    smell entry (touch only: distance 0, angle 0). Computed for every logged cycle, so it serves both the scene of t and the labels from t+1."""
    entries = percepts.copy()
    for sense, flag in zip(SENSES, FLAG_NAMES):
        entries[flag] = entries["sense"] == sense
    entries["has_geometry"] = entries["sees"] | entries["smells"]
    group_keys = ["creature_key", "cycle", "object_key"]
    by_object = entries.groupby(group_keys, sort=False)
    merged = by_object.agg(first_rank=("rank", "min"), object_type=("object_type", "first"), sees=("sees", "any"),
                           smells=("smells", "any"), touches=("touches", "any"), contact=("contact", "any")).reset_index()
    geometry_entries = (entries[entries["has_geometry"]].sort_values(group_keys + ["rank"])
                        .drop_duplicates(group_keys)[group_keys + ["distance", "angle"]])
    merged = merged.merge(geometry_entries, on=group_keys, how="left")
    merged["distance"] = merged["distance"].fillna(0.0)   # touch only (or self): the placeholder
    merged["angle"] = merged["angle"].fillna(0.0)
    return merged


def target_object_keys(steps: pd.DataFrame, percepts: pd.DataFrame) -> np.ndarray:
    """The object of the entry the executed act used: the entry at `target_rank` of the cycle's list (-1 if the list has no such entry).
    Only that entry decides the target; `target_key` is not read."""
    used_entry = steps[["creature_key", "cycle", "target_rank"]].merge(
        percepts[["creature_key", "cycle", "rank", "object_key"]].rename(columns={"rank": "target_rank"}),
        on=["creature_key", "cycle", "target_rank"], how="left")
    return used_entry["object_key"].fillna(-1).to_numpy(dtype=np.int64)


def step_level_arrays(steps: pd.DataFrame, window: int) -> tuple[pd.DataFrame, dict[str, np.ndarray]]:
    """The valid steps (a decision at cycle + 1 follows) in the old builder's order, and the old builder's step-level arrays for them."""
    no_percepts = pd.DataFrame({"creature_key": pd.Series(dtype=np.int64), "cycle": pd.Series(dtype=np.int64), "rank": pd.Series(dtype=np.int32),
                                "object_key": pd.Series(dtype=np.int64), "object_type": pd.Series(dtype=str),
                                "distance": pd.Series(dtype=float), "angle": pd.Series(dtype=float), "contact": pd.Series(dtype=bool)})
    old = D.build_from_frames(steps.drop(columns=["target_rank"]), no_percepts, window=window)
    ordered = steps.sort_values(["creature_key", "cycle"]).reset_index(drop=True)
    next_cycle = ordered.groupby("creature_key")["cycle"].shift(-1)
    valid_steps = ordered[(next_cycle == ordered["cycle"] + 1).to_numpy()].reset_index(drop=True)
    assert np.array_equal(valid_steps["cycle"].to_numpy(), old["cycle"]) and np.array_equal(valid_steps["creature_key"].to_numpy(), old["creature"])
    return valid_steps, {k: old[k] for k in STEP_LEVEL_KEYS if k in old}


def build_objects_from_frames(steps: pd.DataFrame, percepts: pd.DataFrame, max_slots: int = D.S, window: int = 0) -> dict[str, np.ndarray]:
    """The arrays of `ml.scene.data.build_from_frames` (same keys and meaning) plus `sees`, `smells`, `touches` [N, max_slots] and
    `target_sense` [N] (bit 1 seen, bit 2 smelled, bit 4 touched; 0 for a self target or no target)."""
    valid_steps, out = step_level_arrays(steps, window)
    row_count = len(valid_steps)
    valid_steps["n"] = np.arange(row_count)
    valid_steps["target_object"] = target_object_keys(valid_steps, percepts)
    objects = merge_entries_per_object(percepts)

    current = objects.merge(valid_steps[["creature_key", "cycle", "n", "target_object"]], on=["creature_key", "cycle"], how="inner")
    current["is_target"] = current["object_key"] == current["target_object"]
    current = current.sort_values(["n", "is_target", "first_rank"], ascending=[True, False, True])
    current["slot"] = current.groupby("n").cumcount()
    current = current[current["slot"] < max_slots]

    following = objects[["creature_key", "cycle", "object_key", "distance", "angle", "contact"]].copy()
    following["cycle"] = following["cycle"] - 1
    following = following.rename(columns={"distance": "n_distance", "angle": "n_angle", "contact": "n_contact"})
    current = current.merge(following, on=["creature_key", "cycle", "object_key"], how="left")

    out.update(slot_arrays(current, row_count, max_slots))
    out["tkey"] = valid_steps["target_object"].to_numpy(dtype=np.int64)
    out["target_sense"] = target_sense_codes(out)
    return out


def slot_arrays(current: pd.DataFrame, row_count: int, max_slots: int) -> dict[str, np.ndarray]:
    """Scatter the per-object rows into [N, max_slots] arrays (padding: type -1, mask False, zeros)."""
    rows, slots = current["n"].to_numpy(), current["slot"].to_numpy()

    def scatter(values, dtype, fill=0):
        array = np.full((row_count, max_slots), fill, dtype=dtype)
        array[rows, slots] = values
        return array

    type_index = current["object_type"].map({t: i for i, t in enumerate(D.TYPES)}).to_numpy()
    is_self = type_index == D.SELF
    angle = current["angle"].to_numpy(dtype=np.float64)
    next_angle = np.nan_to_num(current["n_angle"].to_numpy(dtype=np.float64))
    present = current["n_distance"].notna().to_numpy() | is_self
    hidden_next = is_self | ~present
    return {
        "typ": scatter(type_index, np.int8, -1),
        "mask": scatter(True, bool, False),
        "key": scatter(current["object_key"].to_numpy(), np.int64, -1),
        "dist": scatter(np.where(is_self, 0.0, current["distance"].to_numpy()), np.float32),
        "sin": scatter(np.where(is_self, 0.0, np.sin(angle)), np.float32),
        "cos": scatter(np.where(is_self, 0.0, np.cos(angle)), np.float32),
        "contact": scatter(current["contact"].to_numpy(dtype=bool) & ~is_self, bool, False),
        "sees": scatter(current["sees"].to_numpy(dtype=bool) & ~is_self, bool, False),
        "smells": scatter(current["smells"].to_numpy(dtype=bool) & ~is_self, bool, False),
        "touches": scatter(current["touches"].to_numpy(dtype=bool) & ~is_self, bool, False),
        "n_present": scatter(present, bool, False),
        "n_dist": scatter(np.where(hidden_next, 0.0, current["n_distance"].fillna(0).to_numpy()), np.float32),
        "n_sin": scatter(np.where(hidden_next, 0.0, np.sin(next_angle)), np.float32),
        "n_cos": scatter(np.where(hidden_next, 0.0, np.cos(next_angle)), np.float32),
        "n_contact": scatter(current["n_contact"].fillna(False).to_numpy(dtype=bool) & ~is_self, bool, False),
    }


def target_sense_codes(out: dict[str, np.ndarray]) -> np.ndarray:
    """Which senses report the target this cycle, as bits (1 seen, 2 smelled, 4 touched); 0 when the target is self or absent."""
    is_target = (out["key"] == out["tkey"][:, None]) & out["mask"]
    code = np.zeros(len(out["tkey"]), dtype=np.int8)
    for bit, flag in ((1, "sees"), (2, "smells"), (4, "touches")):
        code |= np.where((is_target & out[flag]).any(1), bit, 0).astype(np.int8)
    return code


def load_split_objects(root: str, trials: list[int], densities=("dense", "mid", "sparse"), window: int = 0) -> dict[str, np.ndarray]:
    return D.concat([build_trial_objects(root, density, trial, window=window) for density in densities for trial in trials])
