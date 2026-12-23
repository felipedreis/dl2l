"""Export a scene model (v3: one step of history; v4: 24-cycle window) to TorchScript for the Java creature, and write a parity fixture.
Run: PYTHONPATH=. ml/.venv/bin/python -m ml.scene.export --ckpt ml/checkpoints/a6_scene_v3/scene_model.pt --name v3 --out src/main/resources/models/scene
Inputs (all float32 except the ints): feat [B,12,12], mask [B,12] (0/1 float), is_target [B,12] (0/1 float), action [B] (int64), h [B,4],
prev_action [B] or [B,24] (int64, -1 none), prev_dh [B,4] or [B,24,4]. Outputs: geo [B,12,3], contact [B,12], present [B,12], dh [B,4]."""
import argparse
import json
import os

import numpy as np
import torch

import ml.scene.model as M
from ml.scene.model import SceneModel
from ml.scene.model_window import SceneModelWindow


class OneOut(torch.nn.Module):
    """A Linear with one output as multiply-and-sum: the same numbers, but the oneDNN matmul of the aarch64 libtorch inside the container
    fails ("could not create a primitive descriptor for a matmul primitive") on a one-column weight."""

    def __init__(self, lin):
        super().__init__()
        self.w = torch.nn.Parameter(lin.weight.detach().clone().reshape(-1), requires_grad=False)
        self.b = torch.nn.Parameter(lin.bias.detach().clone(), requires_grad=False)

    def forward(self, x):
        return (x * self.w).sum(-1, keepdim=True) + self.b


class Wrapper(torch.nn.Module):
    def __init__(self, m):
        super().__init__()
        self.m = m

    def forward(self, feat, mask, is_target, action, h, prev_action, prev_dh):
        o = self.m(feat, mask > 0.5, is_target > 0.5, action, h, prev_action, prev_dh)
        return o["geo"], o["contact"], o["present"], o["dh"]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--ckpt", required=True)
    ap.add_argument("--name", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    ck = torch.load(a.ckpt, map_location="cpu")
    window = bool(ck.get("window", False))
    m = SceneModelWindow() if window else SceneModel(history=ck.get("history", False))
    m.load_state_dict(ck["state"], strict=False)
    m.eval()
    ref = Wrapper(m).eval()
    m.contact, m.present = OneOut(m.contact), OneOut(m.present)
    w = Wrapper(m).eval()
    g = torch.Generator().manual_seed(0)

    def rand(B):
        feat = torch.randn(B, 12, M.FEAT, generator=g)
        mask = (torch.rand(B, 12, generator=g) < 0.5).float()
        mask[:, 0] = 1.0
        is_t = torch.zeros(B, 12)
        is_t[:, 0] = 1.0
        act = torch.randint(0, 7, (B,), generator=g)
        h = torch.rand(B, 4, generator=g) * 3
        if window:
            pa = torch.randint(-1, 7, (B, 24), generator=g)
            pd = torch.randn(B, 24, 4, generator=g) * 0.05
        else:
            pa = torch.randint(-1, 7, (B,), generator=g)
            pd = torch.randn(B, 4, generator=g) * 0.05
        return feat * mask.unsqueeze(-1), mask, is_t, act, h, pa, pd

    x0 = rand(7)
    with torch.no_grad():
        d = max(float((a - b).abs().max()) for a, b in zip(ref(*x0), w(*x0)))
    print(f"{a.name}: one-output heads as multiply-and-sum, difference to the Linear = {d:.2e}")
    ex = rand(5)
    traced = torch.jit.trace(w, ex, check_trace=False)
    os.makedirs(f"{a.out}/{a.name}", exist_ok=True)
    traced.save(f"{a.out}/{a.name}/scene_model.pt")
    worst = 0.0
    for B in (1, 3, 17, 40):
        x = rand(B)
        with torch.no_grad():
            ref, got = w(*x), traced(*x)
        for r, t in zip(ref, got):
            worst = max(worst, float((r - t).abs().max()))
    print(f"{a.name}: traced, worst difference to eager over batch sizes 1/3/17/40 = {worst:.2e}")
    x = rand(4)
    with torch.no_grad():
        out = w(*x)
    json.dump({"dh_std": m.dh_std.tolist(), "geo_std": m.geo_std.tolist()}, open(f"{a.out}/{a.name}/scales.json", "w"))
    fx = {"window": window, "inputs": {k: v.tolist() for k, v in zip(("feat", "mask", "is_target", "action", "h", "prev_action", "prev_dh"), x)},
          "outputs": {k: v.tolist() for k, v in zip(("geo", "contact", "present", "dh"), out)}}
    json.dump(fx, open(f"{a.out}/{a.name}/parity_fixture.json", "w"))


if __name__ == "__main__":
    main()
