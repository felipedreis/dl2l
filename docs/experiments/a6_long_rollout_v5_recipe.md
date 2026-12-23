# Recipe: long rollouts of the scene models v5 and v6 on the approach-commitment data (descriptive)

Epic #139 · Written 2026-12-17, **before any rollout is run** · Script `analysis/diagnostics/a6_long_rollout_v5.py` (new) · Data `ml/data_a6_approach` (CCAD, 3 densities x trials 1-8 = seeds 20100-20107, 5 creatures per trial, 120 creatures, approach commitment 0.5, corrected perception, sense log; read in `docs/reports/a6_approach_checks_output.txt`) · Models: v5 and v6, seeds 0-2 (`ml/checkpoints/a6_scene_v5_s*`, `a6_scene_v6_s*`; `docs/reports/a6_scene_v5_report.md`) · Template: `docs/experiments/a6_long_rollout_pilot_recipe.md` and `analysis/diagnostics/a6_long_rollout.py`.

None of the a6_approach data was used to train v5 or v6 (they were trained on a6_collect2 trials 1-6). The a6_collect2 offline test (trial 8, seed 20507) is not read. a6_collect2 is read only for its train trials 1-6, to fit the constant-step baseline (below). Already known before this recipe (P1-P5 read, no model run): there are 49,435 runs of at least 10 consecutive APPROACH decisions on the same target, all 120 creatures have at least one, and a6_collect2's train trials have none (longest 6).

## Purpose
Measure how v5 and v6 behave when rolled APPROACH by APPROACH over many steps, on approaches the real creature made, against two simple baselines and with the seed spread. This scores nothing as pass/fail and does **not** choose between v5 and v6: no pass/fail rule and no cutoff to choose between v5 and v6 is set here; that rule is written with the researcher later.

## Rows
Transitions are built with the v5/v6 builder (`ml/scene/data_objects.py`: one slot per object, sense flags, the target in slot 0, the 24-cycle window), per trial, on all 24 trials.
- **A run** is a maximal sequence of transitions of one creature on consecutive cycles whose action is APPROACH with the same target object (`tkey`). Its length L is the number of APPROACH decisions; the target is in slot 0 of every row of the run.
- **Long runs**: the start row of every run with L >= 10. **How the run ends** is read from the labels of its last row (the next cycle): *contact* (target present and in contact), *target left* (target absent), *maximum* (L >= 40, target present without contact), *other*.
- **Medium runs** (target loss): the start row of every run with 3 <= L <= 9 whose target is farther than 20 units at the start (as in the pilot script).

## Rollout
From the scene at the start row, each model is rolled with action APPROACH at every step, target = slot 0 while the model keeps it, its own predicted scene fed back (distance, bearing, contact, still-there of every slot; the other objects are carried by the model), drives updated with its predicted change, the history (one step for v5, the 24-cycle window for v6) pushed with APPROACH and the predicted change of the drives. The sense flags are kept from the first cycle, and a slot the model drops is zeroed, flags included (as in the v5 report's rollouts). Long runs are rolled 47 steps (the longest run), medium runs 9.
v3 and v4 (three seeds each: `a6_scene_v3`, `_seed1`, `_seed2`; `a6_scene_v4`, `_seed1`, `a6_cmp/v4_s2`) are reference rows, rolled the same way on scenes built with the old builder (`ml/scene/data.py`) from the same trials; the script checks the two builders give the same rows, objects and slots, and every row is scored against the new builder's truth.

## Metrics (those of the pilot recipe)
1. **Distance error of the target** after 1, 2, 3, 5, 8, 10, 12, 15 steps: absolute difference between the rolled distance and the real distance at row start + j, over the long runs with L > j. Baselines: *nothing changes* (the start distance) and *constant step* (start distance minus j times the mean one-step reduction of the target's distance on APPROACH rows of a6_collect2 train trials 1-6 whose target is present next and farther than 30 units, floored at 0).
2. **Contact**, on the long runs that end in contact (the real contact step is L): the first step at which the model predicts contact (none within 47 steps is recorded as 48); the share of rolls predicting contact within the 47 steps; the share within 3 steps of the real one; the share of rolls that predict contact before step 5 (*false early contact*: every such run is at least 10 long); the median predicted and real step; the mean signed difference (predicted minus real).
3. **Target loss**: on long runs that end in contact, the share of rolls where the model's target is gone at step L; on medium runs, the share where the real and the model's still-there flag of the target after L steps agree, with the real and predicted still-there shares.

## Reading
- Each number is computed per creature (mean over its rows), then the mean over the creatures that contribute rows, for each seed; the table shows the mean over the three seeds and the range of the per-seed numbers. The number of contributing creatures is reported next to every metric (it falls for the longer steps).
- Paired comparisons by creature: v6 - v5, v5 - constant step, v6 - constant step, v5 - nothing changes, v6 - nothing changes, v3 - v5, v4 - v6; the per-creature value of a model is its mean over the three seeds; 95% interval from 5,000 resamples of the contributing creatures. The number of creatures is stated with every interval. As in the v5 report, a difference is described as larger than the seed spread or not; neither is a pass or a fail.

## Caveats stated in advance
- **Selection**: long runs exist because the device forces the approach until contact, the target leaves, or 40 cycles; most long runs end in contact, so the rows are conditioned on an approach that reached its target. The contact numbers say nothing about approaches that would have failed.
- The forced approaches are out of the models' training distribution (no run of 10 or more in a6_collect2's train trials).
- Runs within a creature overlap in time and in objects; the creature is the unit of the intervals for that reason.

## Not decided here
Any cutoff or pass/fail rule, the choice between v5 and v6, the use of this data for training or for a held-out score, the planner. They wait for the researcher.
