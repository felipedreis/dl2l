# Recipe: the scene model retrained on the corrected world (v5, v6) with one slot per object and the channels as input

Epic #139 · Written 2026-12-17, **before any code or run** · Data: `a6_collect2` (`docs/reports/a6_collect2_report.md`, the world after the vision fix #141) · Decisions of the researcher: train on the entries the creature reads (not a deduplicated, first-entry-kept version); one slot per object with a flag per sense; the model predicts the whole next scene (fixed requirement). Evaluation protocol of `docs/experiments/a6_scene_comparison_recipe.md` (per validation creature, paired intervals, seed range, no pass/fail rule).

## 1. Question
How well does a scene model trained and evaluated in the corrected world predict the next scene and the next drives, and how do the old models v3 and v4 (trained on the faulty perception, one slot per object with the first entry kept and no sense information) do on the same corrected validation data?

## 2. What a slot is (the representation)
One slot per **object** of the cycle's candidate list (the creature's list is not changed). The list holds one entry per sense that reports the object (SEEING, SMELLING, TOUCHING); they are merged into the object's slot:
- **Channel flags** `sees`, `smells`, `touches`: which senses report the object this cycle (all zero for the self entry).
- **Geometry** (distance, bearing): from the sight or smell entry (they are identical: 99.8% of 143,592 pairs have the same distance); if only touch reports the object, the touch placeholder (distance 0, angle 0).
- **Contact:** true if any entry of the object says contact.
- **Order:** the target first, the others in the order their first entry appears (arrival order, the logged `rank`); at most 12 slots. **The target is the object of the entry the executed act used** (`decision_steps.target_rank`).
- **Input per slot (14 numbers):** the 11 of v3/v4 (type one-hot of 6, near and far distance, sin, cos, contact) plus the three flags. Everything else as in v3/v4 (action one-hot, drives, other-objects mean and count, history).

## 3. What is predicted (labels)
The next cycle is the creature's next logged decision (its record must contain it, as before).
- **Still there:** the object has any entry in the next cycle's list, through any sense. The model does not predict next cycle's channel flags.
- **Where it is, and contact** (distance, sin, cos change; contact): the object's next slot geometry (sight or smell, else the touch placeholder); left out of the loss when the object is gone, as before.
- **Drives:** change of the four drives, as before.
So a sight entry that is not seen next cycle but smelled is "still there", with the smell geometry (identical to sight), and one that is not in the list at all is "gone".

## 4. Models and training
| Row | What | Trained |
|---|---|---|
| `v5` | v3's architecture (one step of history) on the new representation | seeds 0, 1, 2 |
| `v6` | v4's architecture (24-cycle window, small transformer) on the new representation | seeds 0, 1, 2 |
Hyper-parameters as v3/v4: AdamW, learning rate 1e-3, batch 1024, one-cycle schedule, 12 epochs, Huber on standardised targets, last epoch (no checkpoint selection), geometry standardised. All train transitions of `a6_collect2` are used (about 1.1 million; v3 sampled 1.2 million of 4.0 million). Split by whole seed across densities: **train 20500-20505 (trials 1-6), validation 20506 (trial 7), offline test 20507 (trial 8, stays closed).**
References on the validation data: `v3` and `v4` (their checkpoints, evaluated on scenes built with the old builder from the same validation data: one slot per object, first entry kept, no flags), `copy` (nothing changes), `table` (fitted on the train trials), `gbm` (one gradient-boosted model per output, applied to every object, on the same per-object features and history; reference only).

## 5. What is measured (validation trial 7 only; 15 creatures)
As in the comparison recipe, section 4: distance error of the target for APPROACH, AVOID and ESCAPE and of the other objects; does the object stay (AUC overall and for the target of an EAT on food); the four drives (squared error, hunger on non-eating cycles, share of hunger steps caught, sleep after SLEEP, tedium on WANDER); after 3 rolled-out steps the agreement of the afforded actions and the accumulated hunger error. Plus, new here: the same numbers split by whether the target is seen, only smelled, or touched. Each number is the mean over seeds with the seed range; comparisons are paired by creature with a 95% interval (5,000 resamples); a difference is detectable only if the interval excludes 0 and the difference exceeds the seed range. The report says "15 validation creatures" next to every interval.

## 6. Not decided here
v5 against v6, and any rule to choose; the long-rollout test on `a6_approach` (own recipe); trial 8; the Java side (scene encoding with one slot per object and the flags, parity test on real scenes) and the planner experiment; changes to the creature (none).

## 7. Code
New files in `ml/scene/` (the object-slot builder, the model with 14 input features, the evaluation additions); the existing builder, models and checkpoints stay untouched and keep working (v3 and v4 are evaluated with them). A test builds slots from a hand-checked list of entries (the example of the design discussion) and checks the labels.
