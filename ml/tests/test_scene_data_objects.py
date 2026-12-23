"""The one-slot-per-object builder of v5/v6 (ml/scene/data_objects.py; docs/experiments/a6_scene_v5_recipe.md, sections 2 and 3)."""
import numpy as np
import pandas as pd

from ml.scene import data as D
from ml.scene import data_objects as DO

CACTUS, ALOE, CREATURE = 273, 565, 1


def steps_frame(cycles, target_ranks, target_keys=None, hunger=None):
    count = len(cycles)
    return pd.DataFrame({
        "creature_key": [CREATURE] * count, "cycle": cycles, "action": ["APPROACH"] * count,
        "target_key": target_keys if target_keys is not None else [0] * count, "target_rank": target_ranks,
        "h_hunger": hunger if hunger is not None else [1.0 + 0.1 * i for i in range(count)],
        "h_sleep": [0.2] * count, "h_pain": [0.0] * count, "h_tedium": [0.5] * count,
    })


def entry(cycle, rank, key, kind, sense, distance, angle, contact):
    return dict(creature_key=CREATURE, cycle=cycle, rank=rank, object_key=key, object_type=kind, distance=distance, angle=angle,
                contact=contact, sense=sense)


def design_example():
    """Cycle 10: the cactus 273 seen (4.0, 2.38), smelled (4.0, 2.38) and touched (0, 0), the aloe 565 smelled at (72.1, -2.48); the
    executed act used the aloe's entry (rank 3). Cycle 11: the cactus only smelled at 4.3, no aloe. Cycle 12 exists so cycle 11 has a row."""
    percepts = pd.DataFrame([
        entry(10, 0, CACTUS, "CACTUS", "SEEING", 4.0, 2.38, True),
        entry(10, 1, CACTUS, "CACTUS", "SMELLING", 4.0, 2.38, True),
        entry(10, 2, CACTUS, "CACTUS", "TOUCHING", 0.0, 0.0, True),
        entry(10, 3, ALOE, "ALOE", "SMELLING", 72.1, -2.48, False),
        entry(11, 0, CACTUS, "CACTUS", "SMELLING", 4.3, 2.30, False),
        entry(12, 0, CACTUS, "CACTUS", "SMELLING", 4.6, 2.20, False),
    ])
    return steps_frame([10, 11, 12], target_ranks=[3, 0, 0]), percepts


def test_design_example_slots_flags_geometry_and_target_first():
    built = DO.build_objects_from_frames(*design_example())
    assert len(built["action"]) == 2                                    # cycles 10 and 11 (12 has no successor)
    assert built["mask"][0].sum() == 2                                   # two objects, not four entries
    assert list(built["key"][0, :2]) == [ALOE, CACTUS]                   # the target (aloe, rank 3) first
    assert built["tkey"][0] == ALOE
    aloe, cactus = 0, 1
    assert (built["sees"][0, aloe], built["smells"][0, aloe], built["touches"][0, aloe]) == (False, True, False)
    assert (built["sees"][0, cactus], built["smells"][0, cactus], built["touches"][0, cactus]) == (True, True, True)
    assert np.isclose(built["dist"][0, cactus], 4.0) and np.isclose(built["sin"][0, cactus], np.sin(2.38), atol=1e-6)
    assert built["contact"][0, cactus] and not built["contact"][0, aloe]
    assert np.isclose(built["dist"][0, aloe], 72.1, atol=1e-5) and np.isclose(built["cos"][0, aloe], np.cos(-2.48), atol=1e-6)
    assert built["typ"][0, aloe] == D.TYPES.index("ALOE") and built["typ"][0, cactus] == D.TYPES.index("CACTUS")
    assert built["target_sense"][0] == 2                                 # the target is only smelled


def test_design_example_labels():
    built = DO.build_objects_from_frames(*design_example())
    aloe, cactus = 0, 1
    assert built["n_present"][0, cactus] and np.isclose(built["n_dist"][0, cactus], 4.3, atol=1e-5)
    assert np.isclose(built["n_sin"][0, cactus], np.sin(2.30), atol=1e-6) and not built["n_contact"][0, cactus]
    assert not built["n_present"][0, aloe]                               # gone: no entry at cycle 11 through any sense
    assert built["n_dist"][0, aloe] == 0 and built["n_sin"][0, aloe] == 0 and built["n_cos"][0, aloe] == 0 and not built["n_contact"][0, aloe]


def test_touch_only_object_gets_the_placeholder_and_self_has_no_flags():
    percepts = pd.DataFrame([
        entry(10, 0, 9, "GREEN_APPLE", "TOUCHING", 0.0, 0.0, True),
        entry(10, 1, CREATURE, "self", None, 0.0, 0.0, False),
        entry(11, 0, 9, "GREEN_APPLE", "SEEING", 3.0, 0.5, True),
    ])
    built = DO.build_objects_from_frames(steps_frame([10, 11], target_ranks=[1, 0]), percepts)
    assert built["key"][0, 0] == CREATURE and built["typ"][0, 0] == D.SELF       # self is the target here
    assert not (built["sees"][0, 0] or built["smells"][0, 0] or built["touches"][0, 0]) and built["n_present"][0, 0]
    assert built["touches"][0, 1] and not built["sees"][0, 1] and built["dist"][0, 1] == 0 and built["cos"][0, 1] == 1.0
    assert built["n_present"][0, 1] and np.isclose(built["n_dist"][0, 1], 3.0) and built["n_contact"][0, 1]
    assert built["target_sense"][0] == 0


def test_no_look_ahead_beyond_the_next_cycle():
    """Row t only reads cycles <= t + 1: changing everything from t + 2 on leaves its features and labels unchanged."""
    steps, percepts = design_example()
    later = steps_frame([13, 14], target_ranks=[0, 0], hunger=[1.3, 1.4])
    steps = pd.concat([steps, later], ignore_index=True)
    percepts = pd.concat([percepts, pd.DataFrame([entry(13, 0, ALOE, "ALOE", "SEEING", 50.0, 0.1, False),
                                                   entry(14, 0, ALOE, "ALOE", "SEEING", 40.0, 0.1, False)])], ignore_index=True)
    reference = DO.build_objects_from_frames(steps, percepts, window=4)
    changed_steps, changed_percepts = steps.copy(), percepts.copy()
    late_steps, late_percepts = changed_steps["cycle"] >= 12, changed_percepts["cycle"] >= 12
    changed_steps.loc[late_steps, "h_hunger"] += 3.0
    changed_steps.loc[late_steps, "action"] = "SLEEP"
    changed_percepts.loc[late_percepts, "distance"] += 25.0
    changed_percepts.loc[late_percepts, "object_key"] = 777
    altered = DO.build_objects_from_frames(changed_steps, changed_percepts, window=4)
    assert reference["cycle"][0] == 10 and altered["cycle"][0] == 10
    for name, values in reference.items():
        assert np.array_equal(values[0], altered[name][0]), name


def test_target_comes_from_the_executed_entry_only():
    """target_key is not read: a wrong target_key does not move the target; a different target_rank does."""
    steps, percepts = design_example()
    reference = DO.build_objects_from_frames(steps, percepts)
    misleading = steps.copy()
    misleading["target_key"] = CACTUS
    assert np.array_equal(DO.build_objects_from_frames(misleading, percepts)["tkey"], reference["tkey"])
    assert np.array_equal(DO.build_objects_from_frames(misleading, percepts)["key"], reference["key"])
    cactus_entry = steps.copy()
    cactus_entry.loc[0, "target_rank"] = 1                               # the smell entry of the cactus
    rebuilt = DO.build_objects_from_frames(cactus_entry, percepts)
    assert rebuilt["tkey"][0] == CACTUS and rebuilt["key"][0, 0] == CACTUS and rebuilt["target_sense"][0] == 1 | 2 | 4


def test_step_level_arrays_are_the_old_builders():
    steps, percepts = design_example()
    old = D.build_from_frames(steps.drop(columns=["target_rank"]), percepts.drop(columns=["sense"]), window=3)
    new = DO.build_objects_from_frames(steps, percepts, window=3)
    for name in ("action", "h", "dh", "prev_action", "prev_dh", "hist_action", "hist_dh", "cycle", "creature"):
        assert np.array_equal(old[name], new[name]), name


def test_at_most_max_slots_and_the_rest_in_first_appearance_order():
    rows = [entry(10, rank, 100 + rank // 2, "RED_APPLE", ("SEEING", "SMELLING")[rank % 2], 10.0 + rank, 0.0, False) for rank in range(30)]
    rows.append(entry(11, 0, 100, "RED_APPLE", "SEEING", 9.0, 0.0, False))
    built = DO.build_objects_from_frames(steps_frame([10, 11], target_ranks=[20, 0]), pd.DataFrame(rows))
    assert built["mask"][0].sum() == D.S
    assert built["key"][0, 0] == 110 and list(built["key"][0, 1:4]) == [100, 101, 102]
    assert np.isclose(built["dist"][0, 1], 10.0)                         # the first sight-or-smell entry of object 100 (rank 0)
