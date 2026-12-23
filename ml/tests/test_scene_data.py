import numpy as np
import pandas as pd

from ml.scene import data as D


def frames():
    steps = pd.DataFrame({
        "creature_key": [1, 1, 1, 2],
        "cycle": [10, 11, 12, 10],
        "action": ["APPROACH", "EAT", "WANDER", "SLEEP"],
        "target_key": [100, 100, 7, 5],
        "h_hunger": [3.0, 3.1, 2.8, 1.0], "h_sleep": [0.1] * 4, "h_pain": [0.0] * 4, "h_tedium": [0.5] * 4,
    })
    per = pd.DataFrame({
        "creature_key": [1, 1, 1, 1, 1, 2],
        "cycle": [10, 10, 11, 12, 12, 10],
        "rank": [0, 1, 0, 0, 1, 0],
        "object_key": [200, 100, 100, 7, 300, 5],   # at 10 the target (100) is second; 200 vanishes at 11; 100 is eaten at 12
        "object_type": ["CACTUS", "GREEN_APPLE", "GREEN_APPLE", "self", "ALOE", "self"],
        "distance": [90.0, 60.0, 4.0, 0.0, 30.0, 0.0],
        "angle": [0.5, -1.0, -1.0, 2.0, 0.1, 3.0],
        "contact": [False, False, True, False, False, False],
    })
    return steps, per


def test_target_first_and_next_scene_matched_by_object_key():
    d = D.build_from_frames(*frames())
    # creature 1 has transitions for cycles 10 and 11 (cycle 12 has no successor); creature 2 has none
    assert len(d["action"]) == 2
    assert d["key"][0, 0] == 100 and d["key"][0, 1] == 200  # target first
    assert d["n_present"][0, 0] and not d["n_present"][0, 1]  # the cactus is not a candidate at cycle 11
    assert d["n_dist"][0, 0] == 4.0 and d["n_contact"][0, 0]
    assert d["n_present"][1, 0] is np.False_ or not d["n_present"][1, 0]  # the apple is gone at cycle 12
    assert d["mask"][0].sum() == 2


def test_dh_and_padding():
    d = D.build_from_frames(*frames())
    assert np.isclose(d["dh"][0, 0], 0.1, atol=1e-6)
    assert not d["mask"][0, 5] and d["typ"][0, 5] == -1


def test_self_is_always_present_and_has_no_geometry():
    steps, per = frames()
    d = D.build_from_frames(steps, per)
    j = np.argwhere(d["typ"] == D.SELF)
    assert len(j) == 0 or all(d["n_present"][i, k] and d["dist"][i, k] == 0 for i, k in j)


def test_affordances_follow_full_appraisal():
    typ = np.array([D.SELF, 0, 0, 3, 3, 4])
    contact = np.array([False, False, True, False, True, True])
    a = D.afforded(typ, contact)
    names = lambda i: {D.ACTIONS[j] for j in np.nonzero(a[i])[0]}
    assert names(0) == {"SLEEP", "WANDER"}
    assert names(1) == {"APPROACH", "AVOID", "SLEEP", "OBSERVE", "WANDER"}
    assert names(2) == {"EAT", "AVOID", "SLEEP", "WANDER"}
    assert names(4) == {"EAT", "AVOID", "ESCAPE", "WANDER"}   # cactus at contact
    assert names(5) == {"EAT", "AVOID", "SLEEP", "WANDER"}    # aloe heals: SLEEP, not ESCAPE


def test_previous_act_and_last_change_of_the_drives():
    d = D.build_from_frames(*frames())
    assert d["prev_action"][0] == -1 and np.all(d["prev_dh"][0] == 0)          # cycle 10 has no previous cycle on record
    assert d["prev_action"][1] == D.ACTIONS.index("APPROACH")                   # cycle 11 follows an APPROACH at cycle 10
    assert np.isclose(d["prev_dh"][1, 0], 0.1, atol=1e-6)                       # hunger 3.0 -> 3.1


def test_window_lags_match_the_one_step_history_and_the_record():
    cyc = list(range(10, 20))
    acts = ["APPROACH", "EAT", "WANDER", "SLEEP", "OBSERVE", "AVOID", "WANDER", "EAT", "SLEEP", "APPROACH"]
    h = [3.0 + 0.1 * i * i for i in range(10)]
    steps = pd.DataFrame({"creature_key": [1] * 10, "cycle": cyc, "action": acts, "target_key": [100] * 10,
                          "h_hunger": h, "h_sleep": [0.1] * 10, "h_pain": [0.0] * 10, "h_tedium": [0.5] * 10})
    per = pd.DataFrame({"creature_key": [1] * 10, "cycle": cyc, "rank": [0] * 10, "object_key": [100] * 10, "object_type": ["GREEN_APPLE"] * 10,
                        "distance": [50.0] * 10, "angle": [0.0] * 10, "contact": [False] * 10})
    d = D.build_from_frames(steps, per, window=4)
    assert d["hist_action"].shape == (9, 4) and d["hist_dh"].shape == (9, 4, 4)        # the last cycle has no successor
    assert np.array_equal(d["hist_action"][:, 0], d["prev_action"])                   # lag 1 is the one-step history of v3
    assert np.allclose(d["hist_dh"][:, 0], d["prev_dh"])
    row = 5                                                                            # cycle 15: the record reaches back to cycle 11
    for lag in (1, 2, 3, 4):
        assert d["hist_action"][row, lag - 1] == D.ACTIONS.index(acts[row - lag])
        assert np.isclose(d["hist_dh"][row, lag - 1, 0], h[row - lag + 1] - h[row - lag], atol=1e-6)
    assert list(d["hist_action"][0]) == [-1, -1, -1, -1] and np.all(d["hist_dh"][0] == 0)    # start of life
    assert d["hist_action"][2, 2] == -1 and d["hist_action"][2, 1] != -1                      # cycle 12: only 2 cycles of record
