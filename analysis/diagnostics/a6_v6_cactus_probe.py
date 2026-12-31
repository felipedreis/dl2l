"""Why planner v6 eats cactus (docs/reports/a6_v6_cactus_note.md): one-step predictions of the v6 model on real scenes, training
(ml/data_a6_collect2, trials 1-6; trial 8 is not read) against the planner creatures of a6_planner_v6_arbiter. Made after the results
of that run were seen. Run: PYTHONPATH=. ml/.venv/bin/python -m analysis.diagnostics.a6_v6_cactus_probe"""
import glob

import numpy as np
import pandas as pd
import torch

from ml.scene import data as D, data_objects as O, model_objects as MO
from ml.scene.export_objects import load

CHECKPOINT = "ml/checkpoints/a6_scene_v6_s0/scene_model.pt"
SOURCES = {"train": "ml/data_a6_collect2/*/trial_[1-6]", "run": "ml/data_a6_planner_v6_arbiter/planner_v6/trial_*"}
HUNGER, TEDIUM = 0, 3
HIGH_HUNGER = 6
LOW_TEDIUM = 2
SAMPLE = 800


def build(pattern):
    parts = []
    for base in sorted(glob.glob(pattern)):
        steps = pd.read_parquet(f"{base}/decision_steps.parquet", columns=O.STEP_COLUMNS)
        percepts = pd.read_parquet(f"{base}/decision_percepts.parquet", columns=O.PERCEPT_COLUMNS)
        built = O.build_objects_from_frames(steps, percepts, window=24)
        built["trial_id"] = np.full(len(built["action"]), len(parts))
        parts.append(built)
    return D.concat(parts)


def eat_cactus_rows(data):
    is_target = (data["key"] == data["tkey"][:, None]) & data["mask"]
    kinds = np.where(is_target.any(1), data["typ"][np.arange(len(is_target)), is_target.argmax(1)], -1)
    return np.where((data["action"] == list(D.ACTIONS).index("EAT")) & (kinds == list(D.TYPES).index("CACTUS")))[0]


def hunger_change(model, batch):
    with torch.no_grad():
        output = model(MO.features_of_batch(batch), batch["mask"], batch["is_target"], batch["action"], batch["h"],
                       batch["prev_action"], batch["prev_dh"])
    return float(output["dh"][:, HUNGER].mean())


def with_drive(batch, drive, values):
    changed, levels = dict(batch), batch["h"].clone()
    levels[:, drive] = values
    changed["h"] = levels
    return changed


def main():
    model, _ = load(CHECKPOINT)
    model.eval()
    rng = np.random.default_rng(0)
    batches = {}
    for name, pattern in SOURCES.items():
        data = build(pattern)
        rows = eat_cactus_rows(data)
        rows = rows[data["h"][rows, HUNGER] >= HIGH_HUNGER]
        rows = rows[rng.permutation(len(rows))[:SAMPLE]]
        batches[name] = MO.to_batch_objects(data, rows, "cpu", window=True)
        high = data["h"][:, HUNGER] >= HIGH_HUNGER
        print(f"{name}: rows with hunger >= {HIGH_HUNGER}: {high.sum()}, of them with tedium < {LOW_TEDIUM}: "
              f"{(high & (data['h'][:, TEDIUM] < LOW_TEDIUM)).sum()}")
    run, train = batches["run"], batches["train"]
    print(f"EAT cactus at hunger >= {HIGH_HUNGER}, predicted hunger change: training rows {hunger_change(model, train):+.4f}, "
          f"run rows {hunger_change(model, run):+.4f}")
    print(f"run rows with the tedium of training rows: {hunger_change(model, with_drive(run, TEDIUM, train['h'][:len(run['h']), TEDIUM])):+.4f}")
    print(f"training rows with tedium set to 0.2: {hunger_change(model, with_drive(train, TEDIUM, 0.2)):+.4f}")


if __name__ == "__main__":
    main()
