import numpy as np
import torch

from ml.scene import data as D
from ml.scene.model import SceneModel, loss_fn, to_batch


def tiny(n=64, seed=0):
    r = np.random.default_rng(seed)
    S = D.S
    d = {
        "typ": r.integers(0, 5, (n, S)).astype(np.int8), "mask": np.zeros((n, S), bool), "key": np.tile(np.arange(S), (n, 1)).astype(np.int64),
        "dist": r.uniform(0, 200, (n, S)).astype(np.float32), "sin": r.uniform(-1, 1, (n, S)).astype(np.float32), "cos": r.uniform(-1, 1, (n, S)).astype(np.float32),
        "contact": r.random((n, S)) < 0.1, "n_present": r.random((n, S)) < 0.8, "n_dist": r.uniform(0, 200, (n, S)).astype(np.float32),
        "n_sin": r.uniform(-1, 1, (n, S)).astype(np.float32), "n_cos": r.uniform(-1, 1, (n, S)).astype(np.float32), "n_contact": r.random((n, S)) < 0.1,
        "action": r.integers(0, 7, n).astype(np.int8), "tkey": np.zeros(n, np.int64), "h": r.uniform(0, 5, (n, 4)).astype(np.float32),
        "dh": r.normal(0, 0.01, (n, 4)).astype(np.float32),
    }
    d["mask"][:, :4] = True
    return d


def test_forward_shapes_and_finite_loss():
    d = tiny()
    m = SceneModel()
    b = to_batch(d, np.arange(32), "cpu")
    assert b["is_target"][:, 0].all() and not b["is_target"][:, 1:].any()
    loss, parts = loss_fn(m, b)
    assert torch.isfinite(loss) and set(parts) == {"pres", "geo", "con", "dh"}


def test_padding_slots_do_not_change_the_prediction_of_real_slots():
    d = tiny()
    m = SceneModel().eval()
    b = to_batch(d, np.arange(8), "cpu")
    from ml.scene.model import featurise
    feat = featurise(b["typ"], b["dist"], b["sin"], b["cos"], b["contact"], b["mask"])
    with torch.no_grad():
        o1 = m(feat, b["mask"], b["is_target"], b["action"], b["h"], b["prev_action"], b["prev_dh"])
        b2 = {k: v.clone() for k, v in b.items()}
        b2["dist"][:, 8:] += 500.0  # padding slots only
        feat2 = featurise(b2["typ"], b2["dist"], b2["sin"], b2["cos"], b2["contact"], b2["mask"])
        o2 = m(feat2, b2["mask"], b2["is_target"], b2["action"], b2["h"], b2["prev_action"], b2["prev_dh"])
    assert torch.allclose(o1["geo"][:, :4], o2["geo"][:, :4], atol=1e-6) and torch.allclose(o1["dh"], o2["dh"], atol=1e-6)


def test_one_gradient_step_lowers_the_loss_on_a_fixed_batch():
    torch.manual_seed(0)
    d = tiny()
    m = SceneModel()
    b = to_batch(d, np.arange(64), "cpu")
    opt = torch.optim.AdamW(m.parameters(), lr=1e-2)
    l0, _ = loss_fn(m, b)
    for _ in range(20):
        l, _ = loss_fn(m, b)
        opt.zero_grad(); l.backward(); opt.step()
    assert l.item() < l0.item()


def test_history_inputs_change_the_drive_prediction_and_none_means_zeros():
    d = tiny()
    m = SceneModel().eval()
    b = to_batch(d, np.arange(8), "cpu")
    from ml.scene.model import featurise
    feat = featurise(b["typ"], b["dist"], b["sin"], b["cos"], b["contact"], b["mask"])
    with torch.no_grad():
        none = m(feat, b["mask"], b["is_target"], b["action"], b["h"], torch.full((8,), -1), torch.zeros(8, 4))
        sleep = m(feat, b["mask"], b["is_target"], b["action"], b["h"], torch.full((8,), 5), torch.zeros(8, 4))
        shifted = m(feat, b["mask"], b["is_target"], b["action"], b["h"], torch.full((8,), -1), torch.full((8, 4), 0.05))
    assert not torch.allclose(none["dh"], sleep["dh"]) and not torch.allclose(none["dh"], shifted["dh"])
    m0 = SceneModel(history=False).eval()   # v2 behaviour: the history is ignored
    with torch.no_grad():
        a = m0(feat, b["mask"], b["is_target"], b["action"], b["h"], torch.full((8,), 5), torch.zeros(8, 4))
        c = m0(feat, b["mask"], b["is_target"], b["action"], b["h"], torch.full((8,), -1), torch.zeros(8, 4))
    assert torch.allclose(a["dh"], c["dh"])


def test_window_model_shapes_padding_and_push_history():
    from ml.scene.model import featurise, push_history
    from ml.scene.model_window import SceneModelWindow
    torch.manual_seed(0)
    m = SceneModelWindow(W=6).eval()
    d = tiny()
    b = to_batch(d, np.arange(8), "cpu")
    feat = featurise(b["typ"], b["dist"], b["sin"], b["cos"], b["contact"], b["mask"])
    pa = torch.randint(0, 7, (8, 6))
    pa[:, 4:] = -1                                   # only 4 cycles of record
    pd = torch.randn(8, 6, 4) * 0.01
    with torch.no_grad():
        o = m(feat, b["mask"], b["is_target"], b["action"], b["h"], pa, pd)
        pd2 = pd.clone()
        pd2[:, 4:] += 5.0                            # values in padding tokens must not matter
        o2 = m(feat, b["mask"], b["is_target"], b["action"], b["h"], pa, pd2)
        none = m(feat, b["mask"], b["is_target"], b["action"], b["h"], torch.full((8, 6), -1), torch.zeros(8, 6, 4))
    assert o["dh"].shape == (8, 4) and torch.isfinite(o["dh"]).all() and torch.isfinite(none["dh"]).all()
    assert torch.allclose(o["dh"], o2["dh"], atol=1e-6)
    assert not torch.allclose(o["dh"], none["dh"])
    a2, d2 = push_history(pa, pd, torch.full((8,), 3), torch.ones(8, 4))
    assert a2[0, 0] == 3 and torch.equal(a2[:, 1:], pa[:, :-1]) and torch.equal(d2[:, 1:], pd[:, :-1])
