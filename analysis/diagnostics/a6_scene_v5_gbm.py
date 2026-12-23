"""The `gbm` reference row of docs/experiments/a6_scene_v5_recipe.md: gradient-boosted models fitted on the train trials of a6_collect2 (one
slot per object, sense flags) and applied to EVERY object of the validation scenes; no object sees the others; no rollouts (reference only).

Per-object features are those of the earlier gbm row (analysis/diagnostics/a6_scene_gbm_reference.py: act, is-target, type, contact, distance,
bearing, slot count, previous act, drives, last change of the drives) plus the three sense flags, the per-object inputs v5/v6 get. Drives: one
model per drive on (act, target type, target contact, target flags, drives, previous act, last change). As in the earlier gbm row the fit uses
400,000 sampled train transitions (the trees do not scale to every slot of 1.1 million rows in reasonable time on this machine).

Writes the validation predictions (present probability, next distance, change of the drives) for a6_scene_v5_compare.py, which computes the
per-creature metrics for every row the same way.

Run: PYTHONPATH=. ml/.venv/bin/python -m analysis.diagnostics.a6_scene_v5_gbm"""
import argparse
import os
import time

import numpy as np
from sklearn.ensemble import HistGradientBoostingClassifier, HistGradientBoostingRegressor

from ml.scene import data as D

DATA = "ml/data_prepared_a6_scene_v5"
PREDICTIONS = "ml/checkpoints/a6_scene_v5_gbm/val_predictions.npz"
KEYS = ["typ", "mask", "key", "dist", "sin", "cos", "contact", "sees", "smells", "touches", "n_present", "n_dist", "action", "h", "dh", "tkey",
        "prev_action", "prev_dh"]
CATEGORICAL_SLOT = [0, 1, 2, 3, 8, 9, 10, 11]   # act, is-target, type, contact, previous act, sees, smells, touches
CATEGORICAL_ROW = [0, 1, 2, 3, 4, 5, 10]        # act, target type, contact, sees, smells, touches, previous act


def load(path, rows=None, seed=0):
    archive = np.load(path)
    arrays = {k: archive[k] for k in KEYS}
    if rows and rows < len(arrays["action"]):
        chosen = np.sort(np.random.default_rng(seed).choice(len(arrays["action"]), rows, replace=False))
        arrays = {k: v[chosen] for k, v in arrays.items()}
    return arrays


def slot_features(d):
    """One row per non-self object slot."""
    rows, slots = np.nonzero(d["mask"] & (d["typ"] != D.SELF))
    is_target = (d["key"] == d["tkey"][:, None])[rows, slots]
    features = np.column_stack([d["action"][rows], is_target, d["typ"][rows, slots], d["contact"][rows, slots],
                                np.minimum(d["dist"][rows, slots], 400), d["sin"][rows, slots], d["cos"][rows, slots], d["mask"].sum(1)[rows],
                                d["prev_action"][rows], d["sees"][rows, slots], d["smells"][rows, slots], d["touches"][rows, slots],
                                d["h"][rows], d["prev_dh"][rows]])
    return features, rows, slots


def row_features(d):
    """One row per transition, for the drives: the act and what the target is."""
    target_slot = np.argmax((d["key"] == d["tkey"][:, None]) & d["mask"], 1)
    rows = np.arange(len(target_slot))
    return np.column_stack([d["action"], d["typ"][rows, target_slot], d["contact"][rows, target_slot], d["sees"][rows, target_slot],
                            d["smells"][rows, target_slot], d["touches"][rows, target_slot], d["h"], d["prev_action"], d["prev_dh"]])


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--train-rows", type=int, default=400_000)
    parser.add_argument("--out", default=PREDICTIONS)
    args = parser.parse_args()
    started = time.time()
    train, validation = load(f"{DATA}/train.npz", args.train_rows), load(f"{DATA}/val.npz")
    train_x, train_rows, train_slots = slot_features(train)
    val_x, val_rows, val_slots = slot_features(validation)
    present_model = HistGradientBoostingClassifier(max_iter=300, categorical_features=CATEGORICAL_SLOT, random_state=0)
    present_model.fit(train_x, train["n_present"][train_rows, train_slots])
    present = np.zeros(validation["mask"].shape, np.float32)
    present[val_rows, val_slots] = present_model.predict_proba(val_x)[:, 1]
    in_view = (train["n_present"][train_rows, train_slots] & (train["n_dist"][train_rows, train_slots] < D.VISION)
               & (train["dist"][train_rows, train_slots] < D.VISION))
    distance_model = HistGradientBoostingRegressor(max_iter=300, categorical_features=CATEGORICAL_SLOT, random_state=0, loss="absolute_error")
    distance_model.fit(train_x[in_view], (train["n_dist"] - train["dist"])[train_rows, train_slots][in_view])
    distance = validation["dist"].copy()
    distance[val_rows, val_slots] = validation["dist"][val_rows, val_slots] + distance_model.predict(val_x)
    train_r, val_r = row_features(train), row_features(validation)
    drives = np.zeros((len(validation["action"]), 4), np.float32)
    for j in range(4):
        drives[:, j] = HistGradientBoostingRegressor(max_iter=300, categorical_features=CATEGORICAL_ROW, random_state=0).fit(train_r, train["dh"][:, j]).predict(val_r)
    os.makedirs(os.path.dirname(args.out), exist_ok=True)
    np.savez(args.out, present=present, dist=distance.astype(np.float32), dh=drives)
    print(f"written {args.out} ({time.time() - started:.0f}s)")


if __name__ == "__main__":
    main()
