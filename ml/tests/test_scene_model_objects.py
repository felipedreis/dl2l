"""v5/v6 (ml/scene/model_objects.py) run on a batch, and the v3/v4 checkpoints still load and run with the unchanged classes."""
import os

import numpy as np
import pytest
import torch

import ml.scene.model as M
from ml.scene.model import featurise, loss_fn, to_batch
from ml.scene.model_objects import (FEAT_OBJECTS, SceneModelObjects, SceneModelObjectsWindow, build_objects, featurise_objects,
                                    loss_fn_objects, to_batch_objects)
from ml.scene.model_variants import build
from ml.tests.test_scene_model import tiny

MAIN_CHECKPOINTS = "/Users/felipeduarte/IdeaProjects/dl2l/ml/checkpoints"
OLD_CHECKPOINTS = [f"{MAIN_CHECKPOINTS}/a6_scene_v3/scene_model.pt", f"{MAIN_CHECKPOINTS}/a6_scene_v4/scene_model.pt"]


def tiny_objects(n=64, seed=0):
    data = tiny(n, seed)
    rng = np.random.default_rng(seed + 1)
    for flag in ("sees", "smells", "touches"):
        data[flag] = rng.random(data["mask"].shape) < 0.5
    data["prev_action"] = rng.integers(-1, 7, n).astype(np.int8)
    data["prev_dh"] = rng.normal(0, 0.01, (n, 4)).astype(np.float32)
    data["hist_action"] = rng.integers(-1, 7, (n, 24)).astype(np.int8)
    data["hist_dh"] = rng.normal(0, 0.01, (n, 24, 4)).astype(np.float32)
    return data


@pytest.fixture(autouse=True)
def reset_module_switches():
    yield
    M.USE_WINDOW, M.USE_PHASE, M.WINDOW_LEN = False, False, None


def test_fourteen_features_and_flags_matter():
    batch = to_batch_objects(tiny_objects(), np.arange(16), "cpu")
    features = featurise_objects(batch["typ"], batch["dist"], batch["sin"], batch["cos"], batch["contact"], batch["sees"], batch["smells"],
                                 batch["touches"], batch["mask"])
    assert features.shape == (16, 12, FEAT_OBJECTS) == (16, 12, 14)
    assert torch.all(features[~batch["mask"]] == 0)
    model = SceneModelObjects().eval()
    with torch.no_grad():
        with_flags = model(features, batch["mask"], batch["is_target"], batch["action"], batch["h"], batch["prev_action"], batch["prev_dh"])
        no_flags = features.clone()
        no_flags[..., -3:] = 0
        without = model(no_flags, batch["mask"], batch["is_target"], batch["action"], batch["h"], batch["prev_action"], batch["prev_dh"])
    assert not torch.allclose(with_flags["present"], without["present"])


def test_v5_and_v6_run_on_a_batch_and_learn():
    torch.manual_seed(0)
    data = tiny_objects()
    for model, window in ((SceneModelObjects(), False), (SceneModelObjectsWindow(W=24), True)):
        M.USE_WINDOW, M.WINDOW_LEN = window, (24 if window else None)
        batch = to_batch_objects(data, np.arange(64), "cpu")
        assert batch["prev_action"].shape == ((64, 24) if window else (64,))
        optimiser = torch.optim.AdamW(model.parameters(), lr=1e-2)
        first, _ = loss_fn_objects(model, batch)
        for _ in range(20):
            loss, parts = loss_fn_objects(model, batch)
            optimiser.zero_grad(); loss.backward(); optimiser.step()
        assert torch.isfinite(first) and loss.item() < first.item() and set(parts) == {"pres", "geo", "con", "dh"}


def test_build_objects_from_checkpoint_flags_round_trip():
    v6 = SceneModelObjectsWindow(W=24)
    state = {"state": v6.state_dict(), "objects": True, "window": True, "W": 24, "history": True}
    rebuilt = build_objects(state)
    rebuilt.load_state_dict(state["state"])
    assert isinstance(rebuilt, SceneModelObjectsWindow) and M.USE_WINDOW and M.WINDOW_LEN == 24
    assert isinstance(build_objects({"objects": True, "window": False}), SceneModelObjects) and not M.USE_WINDOW


@pytest.mark.skipif(not all(os.path.exists(p) for p in OLD_CHECKPOINTS), reason="old checkpoints live in the main checkout only")
def test_old_checkpoints_load_and_run_unchanged():
    data = tiny_objects()
    for path in OLD_CHECKPOINTS:
        checkpoint = torch.load(path, map_location="cpu")
        model = build(checkpoint)
        model.load_state_dict(checkpoint["state"], strict=True)
        model.eval()
        batch = to_batch(data, np.arange(8), "cpu")
        with torch.no_grad():
            out = model(featurise(batch["typ"], batch["dist"], batch["sin"], batch["cos"], batch["contact"], batch["mask"]), batch["mask"],
                        batch["is_target"], batch["action"], batch["h"], batch["prev_action"], batch["prev_dh"])
            loss, _ = loss_fn(model, batch)
        assert out["dh"].shape == (8, 4) and torch.isfinite(out["dh"]).all() and torch.isfinite(loss)
