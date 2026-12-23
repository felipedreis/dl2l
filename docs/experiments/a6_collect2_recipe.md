# Recipe: re-collection of the scene-model data after the vision fix (a6_collect2) and the approach run (a6_approach)

Epic #139 · Written 2026-12-17, **before the runs** · Issue #141 (the detector reported only a part of what lay in the vision cone and smell disk; every earlier experiment ran with the faulty perception, `docs/investigations/a6_perception_vanishing.md`, `docs/plans/issue-141-vision-detection.md`) · Specs `experiments/a6_collect2.yml` and `experiments/a6_approach.yml` · Data `ml/data_a6_collect2`, `ml/data_a6_approach`, HF `a6_collect2/`, `a6_approach/`.

## Why
The scene models v3 and v4 were trained on `a6_collect`, produced with the faulty perception, and the arbiter results they sit next to are affected too. The next scene the model has to predict depends on what the creature perceives, so it has to be retrained on data from the corrected world. The log now also carries the sense of every candidate-set entry and the entry the executed act used (`docs/experiments/a6_perception_log_recipe.md`), and the detector's queries (`perception_queries`).

## What runs (code: `feature/a6-planner` at the head of the merge of the vision fix and the naming pass; image pinned by its `sha-` tag)
- **`a6_collect2`**: the design of `a6_collect` unchanged: `a3_kal` in the plants world, exploration floor 0.15, transition log on, 5 creatures, 60-minute cap, three food densities (dense 500 / mid 250 / sparse 125 apples), 8 seeds shared by the densities: **20500-20507** (disjoint from every earlier run), 24 trials. Split for the world model **by whole seed across densities**: train 20500-20505, validation 20506, offline test 20507; the offline test seed stays closed until a model is chosen.
- **`a6_approach`**: the prepared approach-commitment run (`docs/experiments/a6_approach_recipe.md`), unchanged except that it now runs on the corrected perception and with the new log: three densities, seeds 20100-20107, commitment 0.5, 30-minute cap, 24 trials. Its role is the long approaches for the long-rollout test; whether it is also training data is decided with the researcher after the pilot reads.

## What is read (descriptive; no pass/fail rule)
| # | Question |
|---|---|
| D1 | Tables extract in every trial; `decision_steps` = `arbitration_decisions` per creature; `sense`, `target_rank` and `perception_queries` are present |
| D2 | Perception: share of the objects inside the vision cone and the smell disk that the detector reported (`perception_queries`), and the share of sight entries seen again next cycle (the old code: 23% reported, 27-28% seen again) |
| D3 | Candidate-set entries: share by sense, objects with more than one entry and which senses make them, and the next-cycle successor of an (object, sense) entry (the L3 table of the perception-log recipe, redone on the corrected perception: the successor rule for training is decided on it, not before) |
| D4 | Coverage: share of train-seed decisions at hunger >= 4 and >= 6, rows per (object type, action), deaths and survival per density, as in `a6_collect` |
| D5 | Compared with `a6_collect`: what changed in what the creature sees and does (act mix, eating, hunger) |

## Not decided here
The retraining recipe (new models on the raw entries, the sense as an input, the label rule for the next scene) is written after D2-D3 are read; v3 and v4 stay as they are. The planner experiment is rerun afterwards on seeds disjoint from these.
