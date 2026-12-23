"""Variants of the v3 scene model for the comparison table (docs/experiments/a6_scene_comparison_recipe.md). Every variant predicts the whole scene.

- no_context: nothing about the other objects reaches an object's own prediction (the mean of the other slots and the slot count are zeroed).
  The drive head still pools the slot embeddings, as in v3.
- phase: the creature's own cycle count enters as a one-hot of (cycle mod `period`) for every object and the drive head. The count travels as a
  fifth channel of `prev_dh` (see ml.scene.model.USE_PHASE), so batches, rollouts and push_history work unchanged.
v3 itself (`ml/scene/model.py`) is not modified in behaviour."""
from __future__ import annotations

import torch
import torch.nn as nn
import torch.nn.functional as F

import ml.scene.model as M
from ml.scene.model import FEAT, H_SCALE, N_ACT, N_DRV


class SceneModelVariant(nn.Module):
    window = False
    history = True

    def __init__(self, hidden: int = 128, no_context: bool = False, phase: bool = False, period: int = 20):
        super().__init__()
        self.no_context, self.phase, self.period = no_context, phase, period
        extra = N_ACT + N_DRV + (period if phase else 0)
        d_in = FEAT + 1 + N_ACT + N_DRV + FEAT + 1 + extra
        self.trunk = nn.Sequential(nn.Linear(d_in, hidden), nn.LayerNorm(hidden), nn.GELU(),
                                   nn.Linear(hidden, hidden), nn.LayerNorm(hidden), nn.GELU())
        self.geo = nn.Linear(hidden, 3)
        self.contact = nn.Linear(hidden, 1)
        self.present = nn.Linear(hidden, 1)
        self.dh = nn.Sequential(nn.Linear(2 * hidden + N_ACT + N_DRV + extra, 64), nn.GELU(), nn.Linear(64, N_DRV))
        self.register_buffer("dh_std", torch.ones(N_DRV))
        self.register_buffer("geo_std", torch.ones(3))

    def forward(self, feat, mask, is_target, action, h, prev_action, prev_dh):
        B, S, _ = feat.shape
        m = mask.float().unsqueeze(-1)
        cnt = m.sum(1, keepdim=True)
        ctx = ((feat * m).sum(1, keepdim=True) - feat * m) / (cnt - m).clamp(min=1.0)
        count = cnt / 12.0
        if self.no_context:
            ctx, count = torch.zeros_like(ctx), torch.zeros_like(count)
        a = F.one_hot(action.long(), N_ACT).float()
        hs = h / H_SCALE
        pa = F.one_hot(prev_action.clamp(min=0).long(), N_ACT).float() * (prev_action >= 0).float().unsqueeze(-1)
        hist = [pa, (prev_dh[:, :N_DRV] / self.dh_std).clamp(-10, 10)]
        if self.phase:
            hist.append(F.one_hot((prev_dh[:, N_DRV].long() % self.period), self.period).float())
        hist = torch.cat(hist, -1)
        x = torch.cat([feat, is_target.float().unsqueeze(-1), a.unsqueeze(1).expand(B, S, N_ACT), hs.unsqueeze(1).expand(B, S, N_DRV), ctx,
                       count.expand(B, S, 1), hist.unsqueeze(1).expand(B, S, hist.shape[-1])], -1)
        hid = self.trunk(x) * m
        tgt = (hid * is_target.float().unsqueeze(-1)).sum(1)
        mean = hid.sum(1) / cnt.squeeze(-1).clamp(min=1.0)
        return {"geo": self.geo(hid) * self.geo_std, "contact": self.contact(hid).squeeze(-1), "present": self.present(hid).squeeze(-1),
                "dh": self.dh(torch.cat([tgt, mean, a, hs, hist], -1)) * self.dh_std}


def build(flags: dict):
    """A model from the flags stored in a checkpoint (and the module switches it needs)."""
    from ml.scene.model import SceneModel
    from ml.scene.model_window import SceneModelWindow
    M.USE_WINDOW = bool(flags.get("window", False))
    M.USE_PHASE = bool(flags.get("phase", False))
    if flags.get("window", False):
        M.WINDOW_LEN = flags.get("W") or 24
        return SceneModelWindow(W=M.WINDOW_LEN)
    if flags.get("no_context", False) or flags.get("phase", False):
        return SceneModelVariant(no_context=bool(flags.get("no_context", False)), phase=bool(flags.get("phase", False)))
    return SceneModel(history=bool(flags.get("history", False)))
