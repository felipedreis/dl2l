# Plan: cover the drive space in the scene-model data

Epic #139 · 2026-12-28 · Recipe: `docs/experiments/a6_collect3_recipe.md` (rules, seeds, gates)

## Code changes
1. **Random initial drives (Java, needs a PR).** New simulation setting, off by default: in the simulation configuration, a
   lower and an upper limit of the initial level for each drive (the values of the recipe are in the collection confs, none in the code). When set, `CreatureActor`
   raises each listed drive of the newborn creature to a uniform value from a generator seeded by the run seed and the creature. Today every drive
   starts at 0.18 (`Emotion`). Unit tests: off leaves the levels unchanged; the same seed gives the same levels; levels stay inside the limits.
2. **Data script (Python).** `ml/scene/prepare_objects.py` reads more than one root; the old defaults give the old arrays.
3. **Model name v7 (Java and resources).** Register `v7` with the planner and export `models/scene/v7/`. To be checked: what
   `SceneModels` needs for a new name.

## Order
1. Code change 1, `mvn package`, PR.
2. Pilot (seeds 21000-21001) on CCAD with the playbook; report cell coverage and rows per trial; fix the run size.
3. Collection (21010-21017).
4. Change 2, prepare, train 3 seeds, offline gate.
5. If the gate passes: change 3, recipe check, simulation test.

Each cluster run uses `ansible/run-experiment.yml`.
