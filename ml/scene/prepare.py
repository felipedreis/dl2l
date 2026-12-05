"""Build the train / validation scene-transition arrays from ml/data_a6_collect (trial N has seed 20000+N-1: train 1-6, validation 7, test 8)."""
import argparse
import os
import time

import numpy as np

from ml.scene import data as D

if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default="ml/data_a6_collect")
    ap.add_argument("--out", default="ml/data_prepared_a6_scene")
    ap.add_argument("--train-rows", type=int, default=1_200_000)
    args = ap.parse_args()
    os.makedirs(args.out, exist_ok=True)
    for name, trials, n in (("train", [1, 2, 3, 4, 5, 6], args.train_rows), ("val", [7], 10 ** 9)):
        t0 = time.time()
        d = D.load_split(args.root, trials)
        total = len(d["action"])
        d = D.subsample(d, n) if name == "train" else d
        np.savez(f"{args.out}/{name}.npz", **d)
        print(f"{name}: {total:,} transitions, saved {len(d['action']):,} ({time.time() - t0:.0f}s)")
