"""The scene models v5 and v6 (docs/experiments/a6_scene_v5_recipe.md, section 4): v3's and v4's architectures on the one-slot-per-object
representation of `ml.scene.data_objects`, whose slots carry 14 numbers: the 11 of v3/v4 (type one-hot, near and far distance, sin, cos,
contact) plus the flags sees, smells, touches. Only the width of the per-slot input changes (the slot itself and the other-objects mean both
grow by 3); heads, loss and history are those of v3/v4. The classes in model.py and model_window.py are not modified, so the v3/v4
checkpoints load and run as before."""
from __future__ import annotations

import torch
import torch.nn as nn
import torch.nn.functional as F

import ml.scene.model as M
from ml.scene.data import TYPES, VISION
from ml.scene.model import FEAT, SceneModel, featurise, to_batch
from ml.scene.model_window import SceneModelWindow

N_FLAGS = 3
FEAT_OBJECTS = FEAT + N_FLAGS


def featurise_objects(typ, dist, sin, cos, contact, sees, smells, touches, mask):
    """[B, S, 14]: the 11 features of v3/v4 followed by the three sense flags. Padding slots are all zero."""
    flags = torch.stack([sees.float(), smells.float(), touches.float()], -1) * mask.float().unsqueeze(-1)
    return torch.cat([featurise(typ, dist, sin, cos, contact, mask), flags], -1)


def widened_trunk(old_trunk: nn.Sequential, hidden: int) -> nn.Sequential:
    """The same two-layer trunk with 2 * N_FLAGS more inputs (the slot's flags and the other objects' mean flags)."""
    d_in = old_trunk[0].in_features + 2 * N_FLAGS
    return nn.Sequential(nn.Linear(d_in, hidden), nn.LayerNorm(hidden), nn.GELU(),
                         nn.Linear(hidden, hidden), nn.LayerNorm(hidden), nn.GELU())


class SceneModelObjects(SceneModel):
    """v5: v3 (one step of history) with 14 features per slot. forward() is SceneModel's: it reads the feature width from its input."""
    objects = True
    window = False

    def __init__(self, hidden: int = 128, history: bool = True):
        super().__init__(hidden=hidden, history=history)
        self.trunk = widened_trunk(self.trunk, hidden)


class SceneModelObjectsWindow(SceneModelWindow):
    """v6: v4 (window of the last W cycles read by a small transformer) with 14 features per slot."""
    objects = True

    def __init__(self, hidden: int = 128, W: int = 24, **kwargs):
        super().__init__(hidden=hidden, W=W, **kwargs)
        self.trunk = widened_trunk(self.trunk, hidden)


def to_batch_objects(d, idx, device, window=None):
    """`ml.scene.model.to_batch` plus the sense flags of every slot."""
    batch = to_batch(d, idx, device, window=window)
    for flag in ("sees", "smells", "touches"):
        batch[flag] = torch.as_tensor(d[flag][idx], device=device)
    return batch


def features_of_batch(batch):
    return featurise_objects(batch["typ"], batch["dist"], batch["sin"], batch["cos"], batch["contact"],
                             batch["sees"], batch["smells"], batch["touches"], batch["mask"])


def loss_fn_objects(model, batch):
    """The loss of v3/v4 (`ml.scene.model.loss_fn`), term for term, with the 14-feature input."""
    out = model(features_of_batch(batch), batch["mask"], batch["is_target"], batch["action"], batch["h"], batch["prev_action"], batch["prev_dh"])
    not_self = batch["mask"] & (batch["typ"] != TYPES.index("self"))
    present = batch["n_present"]
    geometry_mask = not_self & present
    loss_present = F.binary_cross_entropy_with_logits(out["present"][not_self], present[not_self].float())
    target_geometry = torch.stack([(batch["n_dist"] - batch["dist"]) / VISION, batch["n_sin"] - batch["sin"], batch["n_cos"] - batch["cos"]], -1)
    loss_geometry = F.huber_loss(out["geo"][geometry_mask] / model.geo_std, target_geometry[geometry_mask] / model.geo_std, delta=1.0)
    loss_contact = F.binary_cross_entropy_with_logits(out["contact"][geometry_mask], batch["n_contact"][geometry_mask].float())
    loss_drives = F.huber_loss(out["dh"] / model.dh_std, batch["dh"] / model.dh_std, delta=1.0)
    total = loss_present + loss_geometry + loss_contact + loss_drives
    return total, {"pres": loss_present.item(), "geo": loss_geometry.item(), "con": loss_contact.item(), "dh": loss_drives.item()}


def build_objects(flags: dict):
    """A v5 or v6 model from the flags stored in its checkpoint; sets the module switches `to_batch` reads (as model_variants.build does)."""
    M.USE_PHASE = False
    M.USE_WINDOW = bool(flags.get("window", False))
    if M.USE_WINDOW:
        M.WINDOW_LEN = flags.get("W") or 24
        return SceneModelObjectsWindow(W=M.WINDOW_LEN)
    return SceneModelObjects(history=True)
