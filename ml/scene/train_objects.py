"""Train v5 (v3 architecture) or v6 (`--window`, v4 architecture) on the one-slot-per-object arrays of ml/scene/prepare_objects.py.

Hyper-parameters of docs/experiments/a6_scene_v5_recipe.md, section 4 (those of v3/v4): AdamW (lr 1e-3, weight decay 1e-4 as in train.py),
batch 1024, one-cycle schedule, 12 epochs, Huber on standardised targets, geometry standardised, every train transition. The checkpoint is
the LAST epoch; the validation loss is printed per epoch for the log only and selects nothing."""
import argparse
import os
import time

import numpy as np
import torch

import ml.scene.model as M
from ml.scene.data import SELF, VISION
from ml.scene.model_objects import SceneModelObjects, SceneModelObjectsWindow, loss_fn_objects, to_batch_objects


def geometry_scale(train):
    """Train std of the three geometry targets over the slots that carry them (not self, still there): v3/v4's --geo-standardise."""
    carried = train["mask"] & (train["typ"] != SELF) & train["n_present"]
    targets = np.stack([((train["n_dist"] - train["dist"]) / VISION)[carried], (train["n_sin"] - train["sin"])[carried],
                        (train["n_cos"] - train["cos"])[carried]], 1)
    return targets.std(0) + 1e-6


def validation_loss(model, validation, rows, device):
    losses = []
    with torch.no_grad():
        for start in range(0, len(rows), 4096):
            loss, parts = loss_fn_objects(model, to_batch_objects(validation, np.sort(rows[start:start + 4096]), device))
            losses.append((loss.item(), parts))
    return float(np.mean([x[0] for x in losses])), {k: float(np.mean([x[1][k] for x in losses])) for k in losses[0][1]}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--data", default="ml/data_prepared_a6_scene_v5")
    parser.add_argument("--out", default="ml/checkpoints/a6_scene_v5")
    parser.add_argument("--epochs", type=int, default=12)
    parser.add_argument("--batch", type=int, default=1024)
    parser.add_argument("--lr", type=float, default=1e-3)
    parser.add_argument("--seed", type=int, default=0)
    parser.add_argument("--window", action="store_true", help="v6: the 24-cycle window read by a small transformer (v4's architecture)")
    parser.add_argument("--window-len", type=int, default=24)
    args = parser.parse_args()
    torch.manual_seed(args.seed)
    rng = np.random.default_rng(args.seed)
    device = "cuda" if torch.cuda.is_available() else "mps" if torch.backends.mps.is_available() else "cpu"
    train = dict(np.load(f"{args.data}/train.npz"))
    validation = dict(np.load(f"{args.data}/val.npz"))
    row_count = len(train["action"])
    M.USE_PHASE = False
    M.USE_WINDOW = args.window
    M.WINDOW_LEN = args.window_len if args.window else None
    model = (SceneModelObjectsWindow(W=args.window_len) if args.window else SceneModelObjects(history=True)).to(device)
    model.dh_std.copy_(torch.as_tensor(train["dh"].std(0) + 1e-6, device=device))
    model.geo_std.copy_(torch.as_tensor(geometry_scale(train), device=device))
    print(f"train {row_count:,}  validation {len(validation['action']):,}  device {device}  geo_std {model.geo_std.tolist()}", flush=True)
    optimiser = torch.optim.AdamW(model.parameters(), lr=args.lr, weight_decay=1e-4)
    steps_per_epoch = row_count // args.batch
    schedule = torch.optim.lr_scheduler.OneCycleLR(optimiser, max_lr=args.lr, total_steps=args.epochs * steps_per_epoch)
    validation_rows = rng.choice(len(validation["action"]), min(100_000, len(validation["action"])), replace=False)
    os.makedirs(args.out, exist_ok=True)
    started_all = time.time()
    for epoch in range(args.epochs):
        started = time.time()
        order = rng.permutation(row_count)
        model.train()
        for step in range(steps_per_epoch):
            loss, _ = loss_fn_objects(model, to_batch_objects(train, np.sort(order[step * args.batch:(step + 1) * args.batch]), device))
            optimiser.zero_grad()
            loss.backward()
            optimiser.step()
            schedule.step()
        model.eval()
        value, parts = validation_loss(model, validation, validation_rows, device)
        print(f"epoch {epoch + 1}/{args.epochs}  val {value:.4f}  " + " ".join(f"{k}={v:.4f}" for k, v in parts.items())
              + f"  ({time.time() - started:.0f}s)", flush=True)
    torch.save({"state": model.state_dict(), "objects": True, "history": True, "window": args.window, "W": args.window_len if args.window else None,
                "seed": args.seed, "epochs": args.epochs}, f"{args.out}/scene_model.pt")
    print(f"saved last epoch to {args.out}/scene_model.pt  (total {time.time() - started_all:.0f}s)")
