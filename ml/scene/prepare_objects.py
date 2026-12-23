"""Build the v5/v6 train and validation arrays (one slot per object, sense flags) from ml/data_a6_collect2.

Trial N has seed 20500+N-1: train 1-6, validation 7. Trial 8 (the offline test) is never read here: there is no option to prepare it
(docs/experiments/a6_scene_v5_recipe.md, section 4). All train transitions are kept (no subsampling). The window of the last W cycles is
stored with every row, so one prepared set serves v5 (which reads lag 1 only, `prev_action` / `prev_dh`) and v6 (the window)."""
import argparse
import os
import time

import numpy as np

from ml.scene.data_objects import load_split_objects

SPLITS = {"train": [1, 2, 3, 4, 5, 6], "val": [7]}

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", default="ml/data_a6_collect2")
    parser.add_argument("--out", default="ml/data_prepared_a6_scene_v5")
    parser.add_argument("--window", type=int, default=24)
    parser.add_argument("--splits", default="train,val", help="comma list of train, val")
    args = parser.parse_args()
    os.makedirs(args.out, exist_ok=True)
    for name in args.splits.split(","):
        started = time.time()
        arrays = load_split_objects(args.root, SPLITS[name], window=args.window)
        np.savez(f"{args.out}/{name}.npz", **arrays)
        print(f"{name}: {len(arrays['action']):,} transitions ({time.time() - started:.0f}s)", flush=True)
