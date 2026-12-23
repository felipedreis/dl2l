"""Fixture for the Java real-scene parity test of v5/v6 (src/test/.../SceneShadowObjectScenesTest): real logged decision cycles of a6_collect2,
validation trial 7 only (all three densities; trial 8 is never read), built with the one-slot-per-object builder (ml/scene/data_objects.py),
with the inputs the Java side needs (the raw entries with their sense in rank order, the drives, the history, the executed target rank), the
Python feature rows of the scene (target first) and the outputs of the v5 and v6 checkpoints (seed 0, the ones exported to
src/main/resources/models/scene/v5|v6) for the target slot and the drives.

About 100 rows, chosen (seeded) to include: an object reported by several senses, an object reported by touch only, the self entry, scenes with
more than 8 objects (and some with more than 12), cycles at the start of life, and random rows. An object reported by touch only is
almost absent from the real data (one object-cycle in the whole of trial 7: touch comes with sight or smell); the rows with a touch entry
("touched") cover the touch flag, and the unit tests cover the touch-only placeholder.
Run: PYTHONPATH=. ml/.venv/bin/python -m analysis.diagnostics.a6_java_parity_fixture_objects"""
import json
import os

import numpy as np
import pandas as pd
import torch

import ml.scene.model as M
from ml.scene import data as D
from ml.scene import data_objects as DO
from ml.scene.model_objects import build_objects, featurise_objects, to_batch_objects

ROOT = os.environ.get("A6_COLLECT2", "/Users/felipeduarte/IdeaProjects/dl2l/ml/data_a6_collect2")
CHECKPOINTS = os.environ.get("A6_CHECKPOINTS", "/Users/felipeduarte/IdeaProjects/dl2l/ml/checkpoints")
TRIAL = 7   # validation; never 8
DENSITIES = ("dense", "mid", "sparse")
OUT = "src/test/resources/models/scene/real_scenes_objects.json"
QUOTAS = (("several_senses", 25), ("touch_only", 20), ("touched", 15), ("self", 15), ("more_than_12", 6), ("more_than_8", 14),
          ("start_of_life", 10), ("random", 10))


def load(name):
    checkpoint = torch.load(f"{CHECKPOINTS}/a6_scene_{name}_s0/scene_model.pt", map_location="cpu")
    model = build_objects(checkpoint)
    model.load_state_dict(checkpoint["state"], strict=True)
    return model.eval(), bool(checkpoint.get("window", False))


def scene_tags(percepts):
    """Per (creature, cycle): which of the wanted cases the logged list shows."""
    entries = percepts.copy()
    per_object = entries.groupby(["creature_key", "cycle", "object_key"]).agg(senses=("sense", "nunique"), only_touch=(
        "sense", lambda senses: set(senses.dropna()) == {"TOUCHING"}))
    per_scene = per_object.groupby(["creature_key", "cycle"]).agg(several=("senses", lambda counts: (counts >= 2).any()),
                                                                 touch_only=("only_touch", "any"), objects=("senses", "size"))
    per_scene["touched"] = (entries["sense"] == "TOUCHING").groupby([entries["creature_key"], entries["cycle"]]).any()
    per_scene["self"] = entries.groupby(["creature_key", "cycle"])["object_type"].apply(lambda types: (types == "self").any())
    return per_scene


def candidate_rows(built, tags):
    """The rows whose executed entry names an object of the scene, with the flags of each case."""
    keys = pd.MultiIndex.from_arrays([built["creature"], built["cycle"]])
    scene = tags.reindex(keys)
    has_target = (built["tkey"] >= 0) & ((built["key"] == built["tkey"][:, None]) & built["mask"]).any(1)
    return has_target, {
        "several_senses": scene["several"].fillna(False).to_numpy(bool), "touch_only": scene["touch_only"].fillna(False).to_numpy(bool),
        "touched": scene["touched"].fillna(False).to_numpy(bool),
        "self": scene["self"].fillna(False).to_numpy(bool), "more_than_12": (scene["objects"].fillna(0) > 12).to_numpy(),
        "more_than_8": (scene["objects"].fillna(0) > 8).to_numpy(), "start_of_life": built["cycle"] < 30,
        "random": np.ones(len(built["cycle"]), bool)}


def pick_rows(pool, rng):
    """(density, row index, case) per wanted row; a row is taken once."""
    chosen, taken = [], set()
    for case, quota in QUOTAS:
        options = [(density, int(row)) for density, (has_target, flags) in pool.items() for row in np.nonzero(has_target & flags[case])[0]]
        options = [option for option in options if option not in taken]
        for index in rng.choice(len(options), min(quota, len(options)), replace=False):
            taken.add(options[index])
            chosen.append((*options[index], case))
    return chosen


def expected_outputs(models, built, row):
    expected, features = {}, None
    for name, (model, windowed) in models.items():
        M.USE_WINDOW, M.WINDOW_LEN = windowed, 24
        batch = to_batch_objects(built, np.array([row]), "cpu")
        feat = featurise_objects(batch["typ"], batch["dist"], batch["sin"], batch["cos"], batch["contact"],
                                 batch["sees"], batch["smells"], batch["touches"], batch["mask"])
        with torch.no_grad():
            out = model(feat, batch["mask"], batch["is_target"], batch["action"], batch["h"], batch["prev_action"], batch["prev_dh"])
        assert bool(batch["is_target"][0, 0]), "the target is the first slot"
        expected[name] = {"p_present": float(torch.sigmoid(out["present"][0, 0])), "d_dist": float(D.VISION * out["geo"][0, 0, 0]),
                          "d_sin": float(out["geo"][0, 0, 1]), "d_cos": float(out["geo"][0, 0, 2]),
                          "p_contact": float(torch.sigmoid(out["contact"][0, 0])), "dh": [float(x) for x in out["dh"][0]]}
        features = feat[0][batch["mask"][0]].tolist()
    return expected, features


def history_of(steps, creature, cycle):
    entries = []
    for lag in range(1, 25):
        if (creature, cycle - lag) in steps.index:
            step = steps.loc[(creature, cycle - lag)]
            entries.append({"cycle": cycle - lag, "action": step["action"], "h": [float(step[f"h_{d}"]) for d in D.DRIVES]})
    return entries


def fixture_row(models, built, row, case, steps, entries_by_scene, density):
    creature, cycle = int(built["creature"][row]), int(built["cycle"][row])
    entries = entries_by_scene[(creature, cycle)]
    step = steps.loc[(creature, cycle)]
    expected, features = expected_outputs(models, built, row)
    return {"density": density, "case": case, "creature": creature, "cycle": cycle, "action": step["action"],
            "target_rank": int(step["target_rank"]), "h": [float(step[f"h_{d}"]) for d in D.DRIVES],
            "perceptions": [{"rank": int(e.rank), "key": int(e.object_key), "type": e.object_type, "distance": float(e.distance),
                             "angle": float(e.angle), "sense": e.sense if isinstance(e.sense, str) else None} for e in entries.itertuples()],
            "history": history_of(steps, creature, cycle), "features": features, "expected": expected}


def main():
    rng = np.random.default_rng(0)
    models = {name: load(name) for name in ("v5", "v6")}
    data, pool = {}, {}
    for density in DENSITIES:
        base = f"{ROOT}/{density}/trial_{TRIAL}"
        steps = pd.read_parquet(f"{base}/decision_steps.parquet")
        percepts = pd.read_parquet(f"{base}/decision_percepts.parquet")
        built = DO.build_trial_objects(ROOT, density, TRIAL, window=24)
        data[density] = (built, steps.set_index(["creature_key", "cycle"]).sort_index(),
                         {key: group.sort_values("rank") for key, group in percepts.groupby(["creature_key", "cycle"])})
        pool[density] = candidate_rows(built, scene_tags(percepts))
    rows = []
    for density, row, case in pick_rows(pool, rng):
        built, steps, entries_by_scene = data[density]
        rows.append(fixture_row(models, built, row, case, steps, entries_by_scene, density))
    with open(OUT, "w") as handle:
        json.dump(rows, handle)
    counts = pd.Series([row["case"] for row in rows]).value_counts().to_dict()
    print(f"{len(rows)} rows -> {OUT}: {counts}")


if __name__ == "__main__":
    main()
