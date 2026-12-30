"""Why planner v7 eats cactus: the saved plan values and the one-step predictions of v7 in the states that the planner creatures reached
(a6_planner_v7_arbiter). Made after the results of that run were seen; not pre-registered; no new run.
Run: /opt/homebrew/bin/python3.13 -m analysis.diagnostics.a6_v7_cactus_probe"""
import glob

import duckdb
import numpy as np
import pandas as pd
import torch

from analysis.diagnostics.a6_v7_gate import CACTUS, EAT, load, predict
from ml.scene import data as D, data_objects as O
from ml.scene.model_objects import to_batch_objects

RUN = "ml/data_a6_planner_v7_arbiter/planner_v7/trial_*"
CHECKPOINTS = [f"ml/checkpoints/a6_scene_v7_s{seed}/scene_model.pt" for seed in range(3)]
ACTS = ("EAT", "WANDER", "AVOID", "ESCAPE")
EDGES = (-np.inf, 2.0, 4.0, 6.0, np.inf)
LABELS = ("<2", "2-4", "4-6", ">=6")
SET_POINT = 0.18


def scan(name):
    return f"read_parquet('{RUN}/{name}.parquet', union_by_name=true)"


def show(title, query):
    print(f"\n## {title}\n{duckdb.sql(query).df().to_string(index=False)}")


def saved_values():
    duckdb.sql(f"""create temp table contact_plans as
        select v.trial, v.cycle, v.action, v.q, v.chosen, s.h_hunger from {scan('planner_values')} v
        join {scan('decision_percepts')} p on p.trial = v.trial and p.cycle = v.cycle and p.rank = v.target_rank
        join {scan('decision_steps')} s on s.trial = v.trial and s.cycle = v.cycle
        where not v.cached and p.object_type = 'CACTUS' and p.contact""")
    show("New plans whose first act is on a cactus in contact", """select action, count(*) offered, sum(chosen::int) chosen,
        median(q) median_value from contact_plans group by 1 order by 1""")
    show("Same scene, same choice set: EAT against the best other act on a cactus in contact", """with best as (select trial, cycle,
            max(q) filter (action = 'EAT') eat, max(q) filter (action <> 'EAT') other from contact_plans group by all)
        select count(*) as n_plans, avg((eat > other)::int) eat_is_best, median(eat - other) median_difference,
            quantile_cont(eat - other, 0.05) p5, quantile_cont(eat - other, 0.95) p95 from best""")
    show("The same by hunger: EAT against the mean of the other acts (compare with 5% of the one-step V difference)", """with scene as (
            select trial, cycle, any_value(h_hunger) hunger, max(q) filter (action = 'EAT') eat, avg(q) filter (action <> 'EAT') other
            from contact_plans group by all)
        select case when hunger < 2 then '<2' when hunger < 4 then '2-4' when hunger < 6 then '4-6' else '>=6' end hunger_range,
            count(*) as n_plans, median(eat - other) median_difference, avg(eat - other) mean_difference from scene group by 1 order by min(hunger)""")
    show("Cactus EAT decisions: first step of a new plan, or a later step of a kept plan", f"""select v.cached, count(*) decisions
        from {scan('planner_values')} v join {scan('decision_steps')} s on s.trial = v.trial and s.cycle = v.cycle
        where v.chosen and s.action = 'EAT' and s.object_type = 'CACTUS' group by 1 order by 1""")


def build():
    parts = []
    for base in sorted(glob.glob(RUN)):
        steps = pd.read_parquet(f"{base}/decision_steps.parquet", columns=O.STEP_COLUMNS)
        percepts = pd.read_parquet(f"{base}/decision_percepts.parquet", columns=O.PERCEPT_COLUMNS)
        built = O.build_objects_from_frames(steps, percepts, window=24)
        parts.append(built)
    return D.concat(parts)


def deficit(levels):
    return torch.linalg.vector_norm(torch.clamp(levels - SET_POINT, min=0), dim=1)


def predictions(model, data, rows, device):
    out = {act: [] for act in ACTS}
    for start in range(0, len(rows), 2048):
        batch = to_batch_objects(data, rows[start:start + 2048], device, window=True)
        for act in ACTS:
            asked = dict(batch, action=torch.full_like(batch["action"], D.ACTIONS.index(act)))
            with torch.no_grad():
                change = predict(model, asked)["dh"]
            value = deficit(batch["h"]) - deficit(batch["h"] + change)
            out[act].append(torch.cat([change[:, :3], value[:, None]], 1).cpu().numpy())
    return {act: np.concatenate(parts) for act, parts in out.items()}


def model_check():
    device = "mps" if torch.backends.mps.is_available() else "cpu"
    data = build()
    is_target = (data["key"] == data["tkey"][:, None]) & data["mask"]
    slot = is_target.argmax(1)
    index = np.arange(len(slot))
    on_cactus = is_target.any(1) & (data["typ"][index, slot] == CACTUS) & data["contact"][index, slot].astype(bool)
    rows = np.where(on_cactus)[0]
    hunger, pain = data["h"][rows, 0], data["h"][rows, 2]
    ate = data["action"][rows] == EAT
    print(f"\n{len(rows):,} decisions on a cactus in contact ({ate.sum():,} EAT)")
    for seed, path in enumerate(CHECKPOINTS):
        predicted = predictions(load(path, device), data, rows, device)
        print(f"\n## seed {seed}: mean one-step prediction for the same scenes, by act")
        for low, high, label in zip(EDGES, EDGES[1:], LABELS):
            inside = (hunger >= low) & (hunger < high)
            for act in ACTS:
                mean = predicted[act][inside].mean(0)
                print(f"  hunger {label:>4} n={inside.sum():>6,} {act:>6}: d_hunger {mean[0]:+.4f}  d_sleep {mean[1]:+.4f}  d_pain {mean[2]:+.4f}  V {mean[3]:+.5f}")
        truth = data["dh"][rows][ate]
        for label, inside in (("pain at floor", pain[ate] < 0.3), ("pain above floor", pain[ate] >= 0.3)):
            print(f"  EAT rows, {label}, n={inside.sum():,}: d_pain true {truth[inside, 2].mean():+.4f} predicted {predicted['EAT'][ate][inside, 2].mean():+.4f}")


if __name__ == "__main__":
    saved_values()
    model_check()
