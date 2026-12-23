"""A structured world model over object slots (docs/plans/jepa-worldmodel-design.md, sections 2 and 5): given the scene, the drives, the action
and its target, predict for every slot whether it is still a candidate next cycle and its distance, bearing and contact, and the change of the
four drives. Permutation-invariant over slots (a per-slot MLP with the mean of the other slots as context, DeepSets style). Features, not a latent."""
from __future__ import annotations

import torch
import torch.nn as nn
import torch.nn.functional as F

from ml.scene.data import ACTIONS, DRIVES, TYPES, VISION

N_TYPES, N_ACT, N_DRV = len(TYPES), len(ACTIONS), len(DRIVES)
FEAT = N_TYPES + 2 + 2 + 1  # type one-hot, near / far distance, sin, cos, contact
H_SCALE = 3.5


def featurise(typ, dist, sin, cos, contact, mask):
    """[B, S, FEAT] from the raw slot state. Padding slots are all zero."""
    m = mask.float().unsqueeze(-1)
    onehot = F.one_hot(typ.clamp(min=0).long(), N_TYPES).float()
    near = (dist / VISION).clamp(0, 1).unsqueeze(-1)
    far = ((dist - VISION) / 1000.0).clamp(0, 2).unsqueeze(-1)
    return torch.cat([onehot, near, far, sin.unsqueeze(-1), cos.unsqueeze(-1), contact.float().unsqueeze(-1)], -1) * m


class SceneModel(nn.Module):
    def __init__(self, hidden: int = 128, history: bool = True):
        """history: also read the creature's previous act and the last change of its drives (the drives have inertia: the effect of an act
        reaches the drives over the following cycles, so (h_t, a_t) alone do not determine h_{t+1})."""
        super().__init__()
        self.history = history
        extra = (N_ACT + N_DRV) if history else 0
        d_in = FEAT + 1 + N_ACT + N_DRV + FEAT + 1 + extra
        self.trunk = nn.Sequential(nn.Linear(d_in, hidden), nn.LayerNorm(hidden), nn.GELU(),
                                   nn.Linear(hidden, hidden), nn.LayerNorm(hidden), nn.GELU())
        self.geo = nn.Linear(hidden, 3)      # change of distance / VISION, of sin, of cos
        self.contact = nn.Linear(hidden, 1)
        self.present = nn.Linear(hidden, 1)
        self.dh = nn.Sequential(nn.Linear(2 * hidden + N_ACT + N_DRV + extra, 64), nn.GELU(), nn.Linear(64, N_DRV))
        self.register_buffer("dh_std", torch.ones(N_DRV))
        self.register_buffer("geo_std", torch.ones(3))  # scale of the geometry targets; v1 (all ones) had a geometry loss ~40x smaller than presence

    def forward(self, feat, mask, is_target, action, h, prev_action=None, prev_dh=None):
        """feat [B,S,FEAT], mask / is_target [B,S] bool, action [B] long, h [B,4]; with history also prev_action [B] long (-1: none)
        and prev_dh [B,4] (h_t - h_{t-1}). Returns a dict of raw outputs."""
        B, S, _ = feat.shape
        m = mask.float().unsqueeze(-1)
        cnt = m.sum(1, keepdim=True)
        ctx = ((feat * m).sum(1, keepdim=True) - feat * m) / (cnt - m).clamp(min=1.0)
        a = F.one_hot(action.long(), N_ACT).float()
        hs = h / H_SCALE
        parts = [feat, is_target.float().unsqueeze(-1), a.unsqueeze(1).expand(B, S, N_ACT),
                 hs.unsqueeze(1).expand(B, S, N_DRV), ctx, (cnt / 12.0).expand(B, S, 1)]
        hist = None
        if self.history:
            pa = F.one_hot(prev_action.clamp(min=0).long(), N_ACT).float() * (prev_action >= 0).float().unsqueeze(-1)
            pd = (prev_dh / self.dh_std).clamp(-10, 10)
            hist = torch.cat([pa, pd], -1)
            parts.append(hist.unsqueeze(1).expand(B, S, N_ACT + N_DRV))
        x = torch.cat(parts, -1)
        hid = self.trunk(x) * m
        tgt = (hid * is_target.float().unsqueeze(-1)).sum(1)
        mean = hid.sum(1) / cnt.squeeze(-1).clamp(min=1.0)
        return {
            "geo": self.geo(hid) * self.geo_std,
            "contact": self.contact(hid).squeeze(-1),
            "present": self.present(hid).squeeze(-1),
            "dh": self.dh(torch.cat([tgt, mean, a, hs] + ([hist] if hist is not None else []), -1)) * self.dh_std,
        }


USE_PHASE = False    # set by the scripts for a phase model: prev_dh then carries the cycle count as a fifth channel
WINDOW_LEN = None    # use only the most recent WINDOW_LEN cycles of a stored window (None: all)
USE_WINDOW = False   # set by the scripts for a window model: the batch then carries the last W cycles instead of the last one


def push_history(prev_a, prev_d, act, dh):
    """The history after one more step: one cycle back (v3) or a window of W cycles (the new step enters at lag 1, the oldest leaves)."""
    if prev_a.dim() == 1:
        if prev_d.shape[-1] > N_DRV:    # phase variants carry the creature's cycle count as an extra channel: one cycle later
            return act.clone(), torch.cat([dh, prev_d[:, N_DRV:] + 1], -1)
        return act.clone(), dh.clone()
    return torch.cat([act.unsqueeze(1), prev_a[:, :-1]], 1), torch.cat([dh.unsqueeze(1), prev_d[:, :-1]], 1)


def to_batch(d, idx, device, window=None):
    """Tensors of the rows `idx` of a dict of numpy arrays (see ml.scene.data)."""
    t = lambda k, dt=None: torch.as_tensor(d[k][idx], device=device) if dt is None else torch.as_tensor(d[k][idx], device=device).to(dt)
    b = {k: t(k) for k in ("typ", "mask", "key", "dist", "sin", "cos", "contact", "n_present", "n_dist", "n_sin", "n_cos", "n_contact", "action", "h", "dh")}
    n = len(b["action"])
    window = USE_WINDOW if window is None else window
    if window and "hist_action" in d:
        w = WINDOW_LEN
        b["prev_action"] = torch.as_tensor(d["hist_action"][idx][:, :w], device=device)
        b["prev_dh"] = torch.as_tensor(d["hist_dh"][idx][:, :w], device=device)
    else:
        b["prev_action"] = torch.as_tensor(d["prev_action"][idx], device=device) if "prev_action" in d else torch.full((n,), -1, device=device)
        b["prev_dh"] = torch.as_tensor(d["prev_dh"][idx], device=device) if "prev_dh" in d else torch.zeros(n, N_DRV, device=device)
    if USE_PHASE:
        b["prev_dh"] = torch.cat([b["prev_dh"], torch.as_tensor(d["cycle"][idx], device=device).float().unsqueeze(1)], 1)
    b["is_target"] = b["key"] == torch.as_tensor(d["tkey"][idx], device=device).unsqueeze(1)
    b["is_target"] &= b["mask"]
    return b


def loss_fn(model, b):
    feat = featurise(b["typ"], b["dist"], b["sin"], b["cos"], b["contact"], b["mask"])
    out = model(feat, b["mask"], b["is_target"], b["action"], b["h"], b["prev_action"], b["prev_dh"])
    mask = b["mask"]
    not_self = mask & (b["typ"] != TYPES.index("self"))
    pres = b["n_present"]
    geo_m = not_self & pres
    l_pres = F.binary_cross_entropy_with_logits(out["present"][not_self], pres[not_self].float())
    tgt_geo = torch.stack([(b["n_dist"] - b["dist"]) / VISION, b["n_sin"] - b["sin"], b["n_cos"] - b["cos"]], -1)
    l_geo = F.huber_loss(out["geo"][geo_m] / model.geo_std, tgt_geo[geo_m] / model.geo_std, delta=1.0)
    l_con = F.binary_cross_entropy_with_logits(out["contact"][geo_m], b["n_contact"][geo_m].float())
    l_dh = F.huber_loss(out["dh"] / model.dh_std, b["dh"] / model.dh_std, delta=1.0)
    return l_pres + l_geo + l_con + l_dh, {"pres": l_pres.item(), "geo": l_geo.item(), "con": l_con.item(), "dh": l_dh.item()}
