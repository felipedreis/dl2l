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


def test_variants_no_context_and_phase():
    import ml.scene.model as MM
    from ml.scene.model import featurise, push_history
    from ml.scene.model_variants import SceneModelVariant
    torch.manual_seed(0)
    d = tiny()
    b = to_batch(d, np.arange(8), "cpu")
    # no_context: changing the OTHER objects must not change a given object's own geometry output
    m = SceneModelVariant(no_context=True).eval()
    feat = featurise(b["typ"], b["dist"], b["sin"], b["cos"], b["contact"], b["mask"])
    d2 = {k: v.clone() for k, v in b.items()}
    d2["dist"][:, 1:4] += 30.0
    feat2 = featurise(d2["typ"], d2["dist"], d2["sin"], d2["cos"], d2["contact"], d2["mask"])
    with torch.no_grad():
        o1 = m(feat, b["mask"], b["is_target"], b["action"], b["h"], b["prev_action"], b["prev_dh"])
        o2 = m(feat2, d2["mask"], d2["is_target"], d2["action"], d2["h"], d2["prev_action"], d2["prev_dh"])
    assert torch.allclose(o1["geo"][:, 0], o2["geo"][:, 0], atol=1e-6) and torch.allclose(o1["present"][:, 0], o2["present"][:, 0], atol=1e-6)
    # the same change of other objects does change the output of a model WITH context
    mc = SceneModelVariant(no_context=False).eval()
    with torch.no_grad():
        c1 = mc(feat, b["mask"], b["is_target"], b["action"], b["h"], b["prev_action"], b["prev_dh"])
        c2 = mc(feat2, d2["mask"], d2["is_target"], d2["action"], d2["h"], d2["prev_action"], d2["prev_dh"])
    assert not torch.allclose(c1["geo"][:, 0], c2["geo"][:, 0], atol=1e-6)
    # phase: the cycle count (fifth channel of prev_dh) matters, one cycle later is carried by push_history, 20 cycles later is the same phase
    mp = SceneModelVariant(phase=True).eval()
    pd = torch.cat([b["prev_dh"], torch.full((8, 1), 7.0)], 1)
    pd2 = torch.cat([b["prev_dh"], torch.full((8, 1), 8.0)], 1)
    pd27 = torch.cat([b["prev_dh"], torch.full((8, 1), 27.0)], 1)
    with torch.no_grad():
        a = mp(feat, b["mask"], b["is_target"], b["action"], b["h"], b["prev_action"], pd)["dh"]
        b8 = mp(feat, b["mask"], b["is_target"], b["action"], b["h"], b["prev_action"], pd2)["dh"]
        a27 = mp(feat, b["mask"], b["is_target"], b["action"], b["h"], b["prev_action"], pd27)["dh"]
    assert not torch.allclose(a, b8) and torch.allclose(a, a27, atol=1e-6)
    pa2, pdd = push_history(b["prev_action"], pd, torch.full((8,), 2), torch.ones(8, 4))
    assert pdd.shape == (8, 5) and torch.all(pdd[:, 4] == 8.0) and torch.all(pdd[:, :4] == 1.0)
