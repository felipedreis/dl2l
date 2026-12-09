# Recipe: a fair comparison table for the scene model

Epic #139 · Written 2026-12-09, **before any run**, after the independent review (`docs/reports/a6_review_opus.md`) · For the researcher's review: nothing here runs until it is approved, and nothing in it is changed afterwards (a change goes into a new recipe).

## 1. Question
What does each part of the scene model contribute, and how much of its apparent skill is just a simple rule? The review found weak baselines, one training seed, and no intervals.

## 2. Fixed requirement
**Every row predicts the whole next scene** (all objects, the drives), because planning needs it. Nothing in this table decides whether to keep that. A row that removes something (the other-objects context, the history) does so *inside* a model that still predicts every object.

## 3. Rows
Same data, split, loss, optimiser, batch and 12 epochs as v3; seeds 0, 1, 2 for every neural row. The checkpoint is the **last epoch**, with no selection on validation (the review noted validation was used to pick checkpoints; in v3 the best epoch was the last, to be checked first).

| Row | What it is | Trained |
|---|---|---|
| `v3` | one step of history, the reference (`ml/scene/model.py`) | seeds 0, 1, 2 (exist; confirm the last epoch was the best) |
| `v3_noctx` | v3 with the mean of the other objects set to zero: each object no longer sees the others | 3 new |
| `v2` | no history at all | 3 new |
| `v3_shuffled` | v3 evaluated with the history inputs shuffled across rows | no training (evaluation only) |
| `v3_phase` | v3 plus the creature's own cycle count as a 20-way one-hot of `cycle mod 20`, given to every object and to the drive head | 3 new |
| `v4` | 24-cycle window, small transformer | seeds 0, 1 exist, 1 new |
| `gbm` | reference only: one gradient-boosted model per output, applied to every object, on the same per-object features and history (no other-objects context) | fit on the training trials |
| `copy`, `table` | "nothing changes"; the train-fitted table | baselines |
| `phase_rule` | baseline for hunger only: +0.0297 on cycles with `cycle mod 20 == 19`, else 0 | baseline |

## 4. What is measured (validation trial 7 only; trial 8 stays closed)
Per validation creature (15 of them), then compared:
1. Distance error of the target for APPROACH, AVOID and ESCAPE; distance error of the other objects.
2. Does the object stay: AUC over all objects, and for the target of an EAT on food.
3. Drives: squared error of each of the four; hunger error on non-eating cycles; the share of hunger steps caught (forecast above 0.015); sleep drive after a SLEEP; tedium error on WANDER.
4. After 3 rolled-out steps (the creature's real actions): afforded actions agreement (Jaccard) and the accumulated hunger error. Same rows for every row of the table.

## 5. How results are read (no pass/fail rule)
- Each number is shown as the mean over the three seeds with the seed range.
- The comparison of two rows is **paired by creature**: a 95% interval from resampling the 15 validation creatures (5 000 resamples) for the difference.
- A difference counts as detectable only if that interval excludes 0 **and** the difference is larger than the seed range. Otherwise the report says "no detectable difference". No thresholds such as 0.8.
- Validation is only 15 creatures (5 per density, one life each); the report says so next to every interval.

## 6. Expected, written down now
- `v3_phase` finds the hunger steps (most of them caught) and keeps v3's tedium error within the seed range, so it beats v4 on balance.
- `v3_noctx` differs from `v3` on few or none of the numbers (objects probably do not interact much); this only describes the model.
- `v2` is worse than `v3` on the drives after an act (SLEEP, EAT) and on presence of the target of an EAT.
- `gbm` is at least as good as `v3` on per-object distance and presence.
- v4's tedium error is above `v3`'s seed range (already seen with two seeds).

## 7. What follows from the results (decided now)
- If `v3_phase` matches `v4` on hunger and sleep and stays inside `v3`'s tedium range, `v3_phase` becomes the model carried forward; `v4` stays in the repository.
- The `gbm` row never replaces the model; the whole-scene output stays.
- No rows are added or changed after seeing results.

## 8. Cost and files
About 12 neural trainings of 4 minutes (9 for v4), one GBM fit, one evaluation script `analysis/diagnostics/a6_scene_compare.py` that computes everything per creature. New code: the phase variant in `ml/scene/` as a new file; `ml/scene/train.py` gains `--keep last` and `--no-context`. Existing models, code and data are left untouched.
