"""The scene model with a window of the creature's own recent past (v4): instead of the last act and the last change of the drives, a small
transformer reads the last W cycles of (act, change of the drives) and hands a summary vector to the same per-slot network as v3. The
reason: some of the drives' dynamics have a rhythm (hunger rises by a fixed step every 20 cycles) that one step of history cannot show.
v1-v3 (`ml/scene/model.py`) are left as they were."""
from __future__ import annotations

import torch
import torch.nn as nn
import torch.nn.functional as F

from ml.scene.model import FEAT, H_SCALE, N_ACT, N_DRV


class SceneModelWindow(nn.Module):
    window = True
    history = True

    def __init__(self, hidden: int = 128, W: int = 24, d_hist: int = 64, hist_out: int = 32, layers: int = 2, heads: int = 4):
        super().__init__()
        self.W = W
        self.hist_out = hist_out
        self.tok = nn.Linear(N_ACT + N_DRV, d_hist)
        self.cls = nn.Parameter(torch.zeros(1, 1, d_hist))
        self.pos = nn.Parameter(torch.randn(1, W + 1, d_hist) * 0.02)   # position = how many cycles ago
        layer = nn.TransformerEncoderLayer(d_hist, heads, 2 * d_hist, dropout=0.0, batch_first=True, norm_first=True)
        self.enc = nn.TransformerEncoder(layer, layers, enable_nested_tensor=False)
        self.to_hist = nn.Linear(d_hist, hist_out)
        d_in = FEAT + 1 + N_ACT + N_DRV + FEAT + 1 + hist_out
        self.trunk = nn.Sequential(nn.Linear(d_in, hidden), nn.LayerNorm(hidden), nn.GELU(),
                                   nn.Linear(hidden, hidden), nn.LayerNorm(hidden), nn.GELU())
        self.geo = nn.Linear(hidden, 3)
        self.contact = nn.Linear(hidden, 1)
        self.present = nn.Linear(hidden, 1)
        self.dh = nn.Sequential(nn.Linear(2 * hidden + N_ACT + N_DRV + hist_out, 64), nn.GELU(), nn.Linear(64, N_DRV))
        self.register_buffer("dh_std", torch.ones(N_DRV))
        self.register_buffer("geo_std", torch.ones(3))

    def encode_history(self, prev_action, prev_dh):
        """prev_action [B, W] (-1 = no record), prev_dh [B, W, 4], lag 1 first. Returns [B, hist_out]."""
        B = prev_action.shape[0]
        pa = F.one_hot(prev_action.clamp(min=0).long(), N_ACT).float() * (prev_action >= 0).float().unsqueeze(-1)
        pd = (prev_dh / self.dh_std).clamp(-10, 10)
        x = self.tok(torch.cat([pa, pd], -1))
        x = torch.cat([self.cls.expand(B, -1, -1), x], 1) + self.pos
        pad = torch.cat([torch.zeros(B, 1, dtype=torch.bool, device=prev_action.device), prev_action < 0], 1)
        return self.to_hist(self.enc(x, src_key_padding_mask=pad)[:, 0])

    def forward(self, feat, mask, is_target, action, h, prev_action, prev_dh):
        B, S, _ = feat.shape
        m = mask.float().unsqueeze(-1)
        cnt = m.sum(1, keepdim=True)
        ctx = ((feat * m).sum(1, keepdim=True) - feat * m) / (cnt - m).clamp(min=1.0)
        a = F.one_hot(action.long(), N_ACT).float()
        hs = h / H_SCALE
        hist = self.encode_history(prev_action, prev_dh)
        x = torch.cat([feat, is_target.float().unsqueeze(-1), a.unsqueeze(1).expand(B, S, N_ACT), hs.unsqueeze(1).expand(B, S, N_DRV), ctx,
                       (cnt / 12.0).expand(B, S, 1), hist.unsqueeze(1).expand(B, S, self.hist_out)], -1)
        hid = self.trunk(x) * m
        tgt = (hid * is_target.float().unsqueeze(-1)).sum(1)
        mean = hid.sum(1) / cnt.squeeze(-1).clamp(min=1.0)
        return {"geo": self.geo(hid) * self.geo_std, "contact": self.contact(hid).squeeze(-1), "present": self.present(hid).squeeze(-1),
                "dh": self.dh(torch.cat([tgt, mean, a, hs, hist], -1)) * self.dh_std}
