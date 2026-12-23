import argparse
import time

import numpy as np
import torch

import ml.scene.model as M
from ml.scene.model import SceneModel, loss_fn, to_batch
from ml.scene.model_window import SceneModelWindow
from ml.scene.model_variants import SceneModelVariant

if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", default="ml/data_prepared_a6_scene")
    ap.add_argument("--out", default="ml/checkpoints/a6_scene")
    ap.add_argument("--epochs", type=int, default=8)
    ap.add_argument("--batch", type=int, default=1024)
    ap.add_argument("--lr", type=float, default=1e-3)
    ap.add_argument("--seed", type=int, default=0)
    ap.add_argument("--window", action="store_true", help="v4: read the last W cycles of the creature's record with a small transformer (needs data prepared with --window)")
    ap.add_argument("--window-len", type=int, default=24, help="with --window: cycles of record the transformer reads (the data must hold at least that many)")
    ap.add_argument("--no-context", action="store_true", help="comparison table: nothing about the other objects reaches an object's own prediction")
    ap.add_argument("--phase", action="store_true", help="comparison table: cycle count mod 20 as a one-hot input")
    ap.add_argument("--keep", default="best", choices=["best", "last"], help="checkpoint: best validation loss (default, as before) or the last epoch")
    ap.add_argument("--no-history", action="store_true", help="v2 behaviour: do not read the previous act and the last change of the drives")
    ap.add_argument("--geo-standardise", action="store_true", help="scale the geometry targets by their train std (v2)")
    args = ap.parse_args()
    torch.manual_seed(args.seed)
    rng = np.random.default_rng(args.seed)
    dev = "mps" if torch.backends.mps.is_available() else "cpu"
    tr = dict(np.load(f"{args.data}/train.npz"))
    va = dict(np.load(f"{args.data}/val.npz"))
    N = len(tr["action"])
    M.USE_WINDOW = args.window
    M.USE_PHASE = args.phase
    if args.window:
        model = SceneModelWindow(W=args.window_len)
        M.WINDOW_LEN = args.window_len
    elif args.no_context or args.phase:
        model = SceneModelVariant(no_context=args.no_context, phase=args.phase)
    else:
        model = SceneModel(history=not args.no_history)
    model = model.to(dev)
    model.dh_std.copy_(torch.as_tensor(tr["dh"].std(0) + 1e-6, device=dev))
    if args.geo_standardise:
        m = tr["mask"] & (tr["typ"] != 5) & tr["n_present"]
        tg = np.stack([((tr["n_dist"] - tr["dist"]) / 150.0)[m], (tr["n_sin"] - tr["sin"])[m], (tr["n_cos"] - tr["cos"])[m]], 1)
        model.geo_std.copy_(torch.as_tensor(tg.std(0) + 1e-6, device=dev))
        print("geo_std", model.geo_std.tolist())
    opt = torch.optim.AdamW(model.parameters(), lr=args.lr, weight_decay=1e-4)
    steps = args.epochs * (N // args.batch)
    sched = torch.optim.lr_scheduler.OneCycleLR(opt, max_lr=args.lr, total_steps=steps)
    vidx = rng.choice(len(va["action"]), 100_000, replace=False)
    best = 1e9
    import os
    os.makedirs(args.out, exist_ok=True)
    for ep in range(args.epochs):
        t0 = time.time()
        perm = rng.permutation(N)
        model.train()
        for i in range(N // args.batch):
            idx = np.sort(perm[i * args.batch:(i + 1) * args.batch])
            loss, parts = loss_fn(model, to_batch(tr, idx, dev))
            opt.zero_grad()
            loss.backward()
            opt.step()
            sched.step()
        model.eval()
        with torch.no_grad():
            vl = []
            for j in range(0, len(vidx), 4096):
                l, p = loss_fn(model, to_batch(va, np.sort(vidx[j:j + 4096]), dev))
                vl.append((l.item(), p))
        v = float(np.mean([x[0] for x in vl]))
        print(f"epoch {ep + 1}/{args.epochs}  val {v:.4f}  " + " ".join(f"{k}={np.mean([x[1][k] for x in vl]):.4f}" for k in vl[0][1]) + f"  ({time.time() - t0:.0f}s)", flush=True)
        if v < best or args.keep == "last":
            best = v
            torch.save({"state": model.state_dict(), "history": model.history, "window": getattr(model, "window", False),
                        "no_context": args.no_context, "phase": args.phase, "W": getattr(model, "W", None)}, f"{args.out}/scene_model.pt")
    print("best val", round(best, 4))
