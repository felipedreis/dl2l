"""Export a one-slot-per-object scene model (v5: one step of history; v6: 24-cycle window; ml/scene/model_objects.py) to TorchScript for the
Java creature, with its scales and a parity fixture. The approach of ml/scene/export.py (whose Wrapper and one-output-head replacement are reused)
with 14 input numbers per slot: the 11 of v3/v4 followed by the flags sees, smells, touches.

Exported in the repository (2026-12-17): seed 0 of each, ml/checkpoints/a6_scene_v5_s0/scene_model.pt -> models/scene/v5 and
ml/checkpoints/a6_scene_v6_s0/scene_model.pt -> models/scene/v6 (docs/reports/a6_scene_v5_report.md).
Run: PYTHONPATH=. ml/.venv/bin/python -m ml.scene.export_objects --ckpt ml/checkpoints/a6_scene_v5_s0/scene_model.pt --name v5 \
         --out src/main/resources/models/scene --fixture src/test/resources/models/scene
Inputs (float32 except the ints): feat [B,12,14], mask [B,12] (0/1), is_target [B,12] (0/1), action [B] (int64), h [B,4],
prev_action [B] or [B,24] (int64, -1 none), prev_dh [B,4] or [B,24,4]. Outputs: geo [B,12,3], contact [B,12], present [B,12], dh [B,4]."""
import argparse
import copy
import json
import os

import torch

from ml.scene.export import OneOut, Wrapper
from ml.scene.model_objects import FEAT_OBJECTS, build_objects

SLOTS = 12
WINDOW = 24


def load(path):
    """The model of a v5/v6 checkpoint, in eval mode, and whether it reads a window."""
    checkpoint = torch.load(path, map_location="cpu")
    assert checkpoint.get("objects"), f"{path} is not a one-slot-per-object model"
    model = build_objects(checkpoint)
    model.load_state_dict(checkpoint["state"], strict=True)
    return model.eval(), bool(checkpoint.get("window", False))


def random_inputs(generator, batch, windowed):
    """Random inputs of the wrapper's signature; the flags are 0/1 and, like every feature, zero on padding slots."""
    feat = torch.randn(batch, SLOTS, FEAT_OBJECTS, generator=generator)
    feat[..., FEAT_OBJECTS - 3:] = (torch.rand(batch, SLOTS, 3, generator=generator) < 0.5).float()
    mask = (torch.rand(batch, SLOTS, generator=generator) < 0.5).float()
    mask[:, 0] = 1.0
    is_target = torch.zeros(batch, SLOTS)
    is_target[:, 0] = 1.0
    action = torch.randint(0, 7, (batch,), generator=generator)
    drives = torch.rand(batch, 4, generator=generator) * 3
    if windowed:
        prev_action = torch.randint(-1, 7, (batch, WINDOW), generator=generator)
        prev_dh = torch.randn(batch, WINDOW, 4, generator=generator) * 0.05
    else:
        prev_action = torch.randint(-1, 7, (batch,), generator=generator)
        prev_dh = torch.randn(batch, 4, generator=generator) * 0.05
    return feat * mask.unsqueeze(-1), mask, is_target, action, drives, prev_action, prev_dh


def worst_difference(first, second):
    return max(float((a - b).abs().max()) for a, b in zip(first, second))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--ckpt", required=True)
    parser.add_argument("--name", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--fixture", required=True, help="directory of the parity fixture (<fixture>/<name>/parity_fixture.json)")
    args = parser.parse_args()
    model, windowed = load(args.ckpt)
    reference = Wrapper(copy.deepcopy(model)).eval()
    model.contact, model.present = OneOut(model.contact), OneOut(model.present)
    wrapper = Wrapper(model).eval()
    generator = torch.Generator().manual_seed(0)

    probe = random_inputs(generator, 7, windowed)
    with torch.no_grad():
        print(f"{args.name}: one-output heads as multiply-and-sum, difference to the Linear = {worst_difference(reference(*probe), wrapper(*probe)):.2e}")
    traced = torch.jit.trace(wrapper, random_inputs(generator, 5, windowed), check_trace=False)
    os.makedirs(f"{args.out}/{args.name}", exist_ok=True)
    traced.save(f"{args.out}/{args.name}/scene_model.pt")
    worst = 0.0
    for batch in (1, 3, 17, 40):
        inputs = random_inputs(generator, batch, windowed)
        with torch.no_grad():
            worst = max(worst, worst_difference(wrapper(*inputs), traced(*inputs)))
    print(f"{args.name}: traced, worst difference to eager over batch sizes 1/3/17/40 = {worst:.2e}")

    inputs = random_inputs(generator, 4, windowed)
    with torch.no_grad():
        outputs = wrapper(*inputs)
    with open(f"{args.out}/{args.name}/scales.json", "w") as handle:
        json.dump({"dh_std": model.dh_std.tolist(), "geo_std": model.geo_std.tolist()}, handle)
    fixture = {"window": windowed, "checkpoint": "ml/checkpoints/" + os.path.basename(os.path.dirname(args.ckpt)) + "/scene_model.pt",
               "inputs": {k: v.tolist() for k, v in zip(("feat", "mask", "is_target", "action", "h", "prev_action", "prev_dh"), inputs)},
               "outputs": {k: v.tolist() for k, v in zip(("geo", "contact", "present", "dh"), outputs)}}
    os.makedirs(f"{args.fixture}/{args.name}", exist_ok=True)
    with open(f"{args.fixture}/{args.name}/parity_fixture.json", "w") as handle:
        json.dump(fixture, handle)


if __name__ == "__main__":
    main()
