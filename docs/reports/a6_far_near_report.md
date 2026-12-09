# Report: does the model's value rank far and near food the way the creature went for them? (offline, validation trial 7)

Epic #139 · Design: [`jepa-worldmodel-design.md`](../plans/jepa-worldmodel-design.md) decision 3 · Model: v4 (window) of [`a6_scene_offline_report.md`](a6_scene_offline_report.md) · Code: `analysis/diagnostics/a6_scene_far_near.py`, `a6_far_near_figure.py`
Offline only. No pass/fail rule. Trial 8 not opened.

**In short.** Valuing a food object only from the model's own dynamics (how many APPROACH steps to contact, discounted, times the hunger EAT removes) agrees with which apple the creature ate first as well as "go for the nearer one" does (83% both), and in the case that matters, when the more nutritious apple is the farther one, scores 75% against 73% for nearer and 63% for a hand-built formula (**the review shows this ranking is not supported, see the note below**). The creature is not an oracle, and part of what it does is forced by a filter, so agreement is consistency, not proof that the values are right.

> **Corrections after the independent review (2026-12-09)** ([`a6_review_opus.md`](a6_review_opus.md)):
> - **Within noise.** Creature-level bootstrap (15 creatures): model minus "nearer" on the hard pairs +1.7 points, 95% interval [-1.4, +5.0]; on all pairs -0.3 [-1.4, +1.0]. Five dense creatures supply 5 937 of the 6 281 hard pairs.
> - **The hand formula was weakened by my constants.** Its step of 4.5 and its type values were read off validation data and 4.5 is close to its worst plausible value (hard-pair accuracy: step 2.7 gives 74.3%, 4.5 gives 63.0%, 6 gives 54.4%). With the train-fitted step of 2.7 it scores 83.2% on all pairs and 74.3% on the hard pairs, against the model's 82.6% and 75.1%.
> - **Lost targets:** the model's value ignores whether the target was predicted gone (41% of far rollouts), valuing it at gamma^41 times E instead of 0.
> - The ground truth is the policy's choice, about half of it random or forced by the `TARGET_DISTANCE` filter. Read the table as "the model is not worse than distance", not as evidence that its values are right.

## Purpose
Valuing a far apple needs APPROACH to be credited with the food at the end. Does the model, rolled forward on its own, give far and near food values that fit how the creature chose between them?

## Method
- Cases: a decision (validation) where two food objects (red or green apples) are in view, 20 to 150 away and not in contact, and the creature ate one of them within 60 cycles; the apple it ate first is the answer. 46 600 such pairs; 20 000 sampled.
- **Model value** of going for an apple: `V = γ^k × E`. `k` = the APPROACH steps the model needs to predict contact with that apple (APPROACH rolled forward on it, at most 40); `E` = the hunger the model predicts EAT removes at contact on it, given the creature's drives and recent past; `γ = 2^(-1/5)`, the discount of the episodic controller. The model picks the apple with the higher V (1.8% ties).
- **Baselines:** the nearer apple; the more nutritious type (green over red, the nearer on a tie); a hand-built formula: type value (green 0.158, red 0.078, from the contact table) × γ^(distance / 4.5).

## Results
![Far vs near](figures/a6_far_near/far_near.png)

| Pairs | n | Model | Nearer | Most nutritious | Hand formula |
|---|---|---|---|---|---|
| the more nutritious apple is the nearer | 4 830 | 84% | 85% | 85% | 85% |
| **the more nutritious apple is the farther** | 6 281 | **75%** | 73% | 27% | 63% |
| all pairs (sampled) | 20 000 | 83% | 83% | 68% | 80% |
| same type, different distance (not read, see below) | 6 908 | 92% | 93% | 93% | 93% |

The model needs a median of 6 APPROACH steps for the nearer apple of a pair and 13 for the farther one.

## Analysis
- **The hard case.** When the better apple is farther, the creature takes the nearer one 73% of the time, so distance often wins over nutrition. "Most nutritious first" is right only 27% of the time, the hand-built formula 63%, the model 75%. The model weighs distance against nutrition more like the creature than the hand formula does.
- **No gain over "nearer" overall.** Where the better apple is nearer, all rules tie at about 84%. The model's 2-point gain over "nearer" in the hard case is small (n = 6 281 pairs, not independent).
- **The same-type row is not a test.** The arbiter runs behind the `TARGET_DISTANCE` filter, which keeps only the nearest instance of each object type (`LearningSettings`, `MASTER_FILTER_ORDER`); the creature cannot pick the farther apple of the same type, so "nearer" is right 93% by construction.
- **Limits:** the creature (`a3_kal` with exploration 0.15) is not optimal, so agreement shows the model's values fit what creatures do, not that they are right; the ground truth is the first apple eaten within 60 cycles, so pairs where the creature ate neither are not in; the 5- to 15-step rollouts behind `k` are extrapolated from one-step training (see `a6_far_object_report.md`); the discount γ is borrowed, not fitted; one model, one seed.
- **What would be decisive:** the outcome of each choice. For a pair where the creature went for the farther apple, did it end better off than the creature that went for the nearer? That needs a planner in the loop or a controlled run.
