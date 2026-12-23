"""The planner's own TorchScript files of v6, cheaper to run than `scene_model.pt` and giving the same outputs
(docs/plans/a6-planner-in-creature.md, "Cost per plan"). `scene_model.pt` (ml.scene.export_objects) is left as it is: the shadow and
the parity tests read it.

`scene_history.pt` is the window's encoder (prev_action [N,24], prev_dh [N,24,4] -> history [N,32]) and `scene_body.pt` the rest of the
model (feat, mask, is_target, action, h, history -> geo, contact, present, dh). All rows of one scene share one window, so the planner
encodes it once per scene instead of once per row. The model classes and checkpoints are not modified.

The trace is made with gradients enabled, as ml.scene.export_objects does: under torch.no_grad the trace takes another attention
operator, which was measured about twice as slow in DJL.

Run: PYTHONPATH=. ml/.venv/bin/python -m ml.scene.export_planner \
         --checkpoint ml/checkpoints/a6_scene_v6_s0/scene_model.pt --out src/main/resources/models/scene/v6"""
import argparse
import copy

import torch

from ml.scene.export import OneOut, Wrapper
from ml.scene.export_objects import load, random_inputs, worst_difference

ROWS = 900
SPLIT_LIMIT = 1e-6


class HistoryEncoder(torch.nn.Module):
    """The window of (act, change of the drives) to the summary vector the per-slot network reads."""

    def __init__(self, model):
        super().__init__()
        self.model = model

    def forward(self, prev_action, prev_dh):
        return self.model.encode_history(prev_action, prev_dh)


class Body(torch.nn.Module):
    """The model's own forward with the summary vector given instead of the window: `encode_history` is replaced on this copy only."""

    def __init__(self, model):
        super().__init__()
        self.model = model

    def forward(self, feat, mask, is_target, action, h, history):
        self.model.encode_history = lambda prev_action, prev_dh: history
        out = self.model(feat, mask > 0.5, is_target > 0.5, action, h, None, None)
        return out["geo"], out["contact"], out["present"], out["dh"]


def split(model):
    return HistoryEncoder(copy.deepcopy(model)).eval(), Body(copy.deepcopy(model)).eval()


def run_split(history, body, inputs):
    return body(*inputs[:5], history(inputs[5], inputs[6]))


def check(label, difference, limit):
    print(f"{label}: largest difference {difference:.2e} (limit {limit:.0e})")
    if difference > limit:
        raise SystemExit(f"{label}: above the limit")


def save_traced(module, example, path):
    """Traces and saves; returns the saved module as it will be loaded."""
    torch.jit.trace(module, example, check_trace=False).save(path)
    return torch.jit.load(path)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--checkpoint", default="ml/checkpoints/a6_scene_v6_s0/scene_model.pt")
    parser.add_argument("--out", default="src/main/resources/models/scene/v6")
    args = parser.parse_args()
    generator = torch.Generator().manual_seed(0)
    model, windowed = load(args.checkpoint)
    assert windowed, "only a model with a window of history has something to split"
    probe = random_inputs(generator, ROWS, windowed)
    original = Wrapper(copy.deepcopy(model)).eval()
    with torch.no_grad():
        check(f"split against the original model, {ROWS} rows",
              worst_difference(original(*probe), run_split(*split(original.m), probe)), SPLIT_LIMIT)
    model.contact, model.present = OneOut(model.contact), OneOut(model.present)
    history, body = split(model)
    example = random_inputs(generator, 5, windowed)
    saved_history = save_traced(history, example[5:], f"{args.out}/scene_history.pt")
    saved_body = save_traced(body, (*example[:5], history(*example[5:])), f"{args.out}/scene_body.pt")
    unsplit = torch.jit.load(f"{args.out}/scene_model.pt")
    with torch.no_grad():
        check(f"saved split against the shipped scene_model.pt, {ROWS} rows",
              worst_difference(unsplit(*probe), run_split(saved_history, saved_body, probe)), SPLIT_LIMIT)


if __name__ == "__main__":
    main()
