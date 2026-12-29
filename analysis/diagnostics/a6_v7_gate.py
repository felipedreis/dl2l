"""The offline gate of docs/experiments/a6_scene_v7_recipe.md, section 4, on the validation rows (trial 7). Trial 8 is never read.

G1: rows whose target is a cactus in contact, asked for EAT: the mean predicted change of hunger is above -0.01 in every hunger range with
at least 100 rows. Seed 0 decides; seeds 1 and 2 are reported.
G2: the squared error of hunger, sleep and pain (each) and of the geometry (the mean over the three targets, distance change / VISION and
the changes of sin and cos, over the slots that carry them) of v7, mean of the 3 seeds, is below that of `copy` (predicts no change).
Reported, not gating: the largest predicted change of tedium.

Run: python3 -m analysis.diagnostics.a6_v7_gate"""
import argparse

import numpy as np
import torch

from ml.scene import data as D
from ml.scene.model_objects import build_objects, features_of_batch, to_batch_objects

EDGES = (-np.inf, 2.0, 4.0, 6.0, np.inf)
LABELS = ("<2", "2-4", "4-6", ">=6")
CACTUS, EAT = D.TYPES.index("CACTUS"), D.ACTIONS.index("EAT")
DRIVES = ("hunger", "sleep", "pain")


def load(path, device):
    checkpoint = torch.load(path, map_location=device, weights_only=False)
    model = build_objects(checkpoint).to(device)
    model.load_state_dict(checkpoint["state"])
    return model.eval()


def predict(model, batch):
    return model(features_of_batch(batch), batch["mask"], batch["is_target"], batch["action"], batch["h"], batch["prev_action"],
                 batch["prev_dh"])


def evaluate(model, data, device, size=4096):
    """Summed squared errors of the model and of copy, and the hunger change predicted for EAT on the cactus rows."""
    sums = {name: np.zeros(2) for name in DRIVES + ("geometry",)}
    counts = {name: 0 for name in sums}
    hunger_level, predicted_hunger, largest_tedium = [], [], 0.0
    for start in range(0, len(data["action"]), size):
        batch = to_batch_objects(data, np.arange(start, min(start + size, len(data["action"]))), device)
        with torch.no_grad():
            out = predict(model, batch)
            largest_tedium = max(largest_tedium, out["dh"][:, 3].abs().max().item())
            for index, name in enumerate(DRIVES):
                truth = batch["dh"][:, index]
                sums[name] += [((out["dh"][:, index] - truth) ** 2).sum().item(), (truth ** 2).sum().item()]
                counts[name] += len(truth)
            carried = batch["mask"] & (batch["typ"] != D.SELF) & batch["n_present"]
            truth = torch.stack([(batch["n_dist"] - batch["dist"]) / D.VISION, batch["n_sin"] - batch["sin"],
                                 batch["n_cos"] - batch["cos"]], -1)[carried]
            sums["geometry"] += [((out["geo"][carried] - truth) ** 2).sum().item(), (truth ** 2).sum().item()]
            counts["geometry"] += truth.numel()
            cactus = (batch["is_target"] & (batch["typ"] == CACTUS) & batch["contact"]).any(1)
            if cactus.any():
                asked = {key: value[cactus] for key, value in batch.items()}
                asked["action"] = torch.full_like(asked["action"], EAT)
                predicted_hunger.append(predict(model, asked)["dh"][:, 0].cpu().numpy())
                hunger_level.append(asked["h"][:, 0].cpu().numpy())
    errors = {name: tuple(sums[name] / counts[name]) for name in sums}
    return errors, np.concatenate(hunger_level), np.concatenate(predicted_hunger), largest_tedium


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--data", default="ml/data_prepared_a6_scene_v7/val.npz")
    parser.add_argument("--checkpoints", nargs="+",
                        default=[f"ml/checkpoints/a6_scene_v7_s{seed}/scene_model.pt" for seed in range(3)])
    parser.add_argument("--rows", type=int, default=0, help="first rows only (a code check); 0: all")
    args = parser.parse_args()
    device = "mps" if torch.backends.mps.is_available() else "cpu"
    data = dict(np.load(args.data))
    if args.rows:
        data = {key: value[:args.rows] for key, value in data.items()}
    results = []
    for seed, path in enumerate(args.checkpoints):
        errors, level, predicted, tedium = evaluate(load(path, device), data, device)
        results.append(errors)
        print(f"seed {seed}: {len(data['action']):,} rows, largest predicted tedium change {tedium:.2g}")
        passed = True
        for low, high, label in zip(EDGES, EDGES[1:], LABELS):
            inside = (level >= low) & (level < high)
            mean = predicted[inside].mean() if inside.any() else float("nan")
            gating = inside.sum() >= 100
            passed &= bool(not gating or mean > -0.01)
            print(f"  G1 hunger {label:>4}: rows {inside.sum():>7,}  mean predicted change {mean:+.5f}{'' if gating else '  (not gating)'}")
        print(f"  G1 seed {seed}: {'pass' if passed else 'FAIL'}")
    print("G2 (mean of the seeds against copy)")
    for name in DRIVES + ("geometry",):
        model_error = float(np.mean([result[name][0] for result in results]))
        copy_error = results[0][name][1]
        print(f"  {name:>8}: v7 {model_error:.6g}  copy {copy_error:.6g}  {'pass' if model_error < copy_error else 'FAIL'}")


if __name__ == "__main__":
    main()
