# Plan: the scene models inside the creature, in shadow mode

Epic #139 · 2026-12-16 · Follows the offline tests (`docs/reports/a6_scene_comparison_report.md`, `a6_long_rollout/`). Nothing here changes what the creature does.

## What
The scene models v3 and v4 (`ml/scene/`) are loaded in the creature (TorchScript through DJL, as the older JEPA models were). Each decision cycle, for every candidate the creature has (every perception it sees, with every act its rules afford on it), each model predicts the target's next state (still there, distance, bearing, contact) and the change of the four drives. The rows go to a new table, `scene_predictions`. The arbiter chooses exactly as before: **shadow mode**, no model controls an action.

## Why shadow first
- The offline tests scored the models on what the old arbiter did. Inside a creature the model sees the scene the creature actually has, with its own record as history, and it can be asked about acts the creature did **not** take, which the logs never contain.
- It tests the whole path (scene built in Java, history, TorchScript in the JVM) without risking the experiment: a wrong prediction cannot change behaviour.
- It gives the data to see where a planner built on these models would disagree with the arbiter, before any planner exists.

## Parts
1. `ml/scene/export.py`: traces a checkpoint to TorchScript (`src/main/resources/models/scene/<v3|v4>/scene_model.pt`) and writes a parity fixture (inputs and Python outputs) for the Java test.
2. `SceneModelExtension` (per-JVM, loads each module once), `SceneShadow` (per creature: builds the slots exactly as `ml/scene/data.py` does — up to 12, target first, the rest in candidate order — keeps the creature's last 24 cycles for the history, runs the models on all candidates in one batch). The slot building and `featurise` now live in `SceneEncoding`, shared with the planner.
3. `scene_predictions` table (`ScenePredictionState`, `TableSchemas`, `tables.py`, `extract.py`): per cycle, model, act and target rank: probability the target stays, change of distance / sin / cos, probability of contact, change of the four drives. The target is the perception of that rank in `decision_percepts`.
4. Setting `sceneShadowModels` (e.g. `"v3,v4"`; empty = off, default) in `LearningSettings`.

## Tests
- Parity: the Java module gives the Python outputs (fixtures) for v3 and v4, and the slot features equal `featurise`.
- Functional: through the creature harness both models write rows for every candidate of every cycle, and the creature chooses the same acts with the shadow on and off.

## Not in this step
Any model controlling an action, any planner, rollouts in Java (they can be run in Python on the logged scenes), choosing between v3 and v4.
