# Report: can the model say how far away a far object is, by rolling APPROACH forward? (offline, validation trial 7)

Epic #139 · Design: [`jepa-worldmodel-design.md`](../plans/jepa-worldmodel-design.md) decision 3 · Model: v3 of [`a6_scene_offline_report.md`](a6_scene_offline_report.md) · Code: `analysis/diagnostics/a6_scene_far_object.py`, `a6_far_object_figure.py`
Offline only. No pass/fail rule: the numbers are read next to a baseline.

**In short.** Rolled forward APPROACH by APPROACH, the model reproduces how fast the distance really shrinks in the only runs where we can check it step by step, and it reaches contact in 99% of cases with a number of steps that grows with distance and tracks the real time to contact better than distance divided by a constant step. But the data hold almost no long approaches (77 runs of 4 or more, none beyond 6), so nothing beyond 3 steps can be compared with reality, and the model's step counts are not on the same scale as the creature's own behaviour.

> **Corrections after the independent review (2026-12-09)** ([`a6_review_opus.md`](a6_review_opus.md)):
> - **"Reaches contact in 99%" is conditioned on success:** part B only keeps approaches whose target the creature actually reached within 60 cycles. Without that filter, 41% of rollouts toward apples 60 to 150 away lose the target; 59% reach contact (reviewer's result).
> - **Part A favours the trivial baseline per run:** the constant step has the lower error at all three steps (2.16 / 2.35 / 3.38 against 2.32 / 2.96 / 4.05, n = 77); the model is right only on the mean.
> - **What held:** the model's time to contact correlates better with the real number of cycles than distance does (reviewer: Spearman 0.75 against 0.56). But the drives and the history alone, in a linear model, reach 0.62 to 0.73, so part of the edge reflects the policy and not the dynamics.
> - **Long rollouts are out of distribution:** the data contain no run of 8 or more consecutive APPROACH decisions, yet rollouts go up to 40 steps. At the 0.5 threshold the model catches 58% of the moments contact begins (precision 74%).

## Purpose
APPROACH has no immediate reward, so a search of depth 1 to 3 cannot see why to approach a far apple. The idea (design note, decision 3): roll the model's own APPROACH forward until it predicts contact, then value the food at that time. Does the model support that?

## Assumptions
- Validation trial 7 (567 k transitions), model v3 (with the previous act and drive change as input). The target is always slot 0; the model never adds objects; "contact" is the model's own predicted contact flag; at most 40 steps.
- **A (strict).** Runs of consecutive APPROACH decisions on the same target in consecutive cycles; the model is rolled from the start of the run and its distance after j steps is compared with the real distance at that cycle. Baselines: nothing changes; a constant step of 2.70 units (the mean one-step reduction over train APPROACH rows at distance > 30).
- **B (loose).** From every APPROACH decision at distance 30 to 150 whose target the creature later reaches (contact within 60 cycles, target still in the scene): the real number of APPROACH decisions on that target until contact, and the real number of cycles (all acts), against the number of APPROACH steps the model needs. Baseline: distance divided by the constant step.

## Results
![Far object](figures/a6_far_object/far_object.png)

**A. Real runs of APPROACH.** Runs on the same target of at least 2 / 3 / 4 / 5 / 6 consecutive decisions: 6 042 / 586 / 100 / 23 / 7; none of 8 or more. Only 77 runs start a run of 4 or more, so the comparison stops at 3 steps.

| Step | Real mean reduction | Model | Constant step | Model MAE | Constant-step MAE | Nothing changes MAE |
|---|---|---|---|---|---|---|
| 1 | 2.0 | 2.5 | 2.7 | 2.32 | 2.16 | 2.63 |
| 2 | 6.5 | 6.5 | 5.4 | 2.96 | 2.35 | 6.50 |
| 3 | 10.9 | 11.0 | 8.1 | 4.05 | 3.38 | 10.88 |

The model gets the average right (a slow first step, then about 4.5 per step). For each single run the constant step has a slightly lower error (n = 77, so not a firm difference).

**B. From an approach to contact.** 63 129 APPROACH decisions at distance 30-150; 15 813 reach contact with the same target within 60 cycles.

| Starting distance | Model steps (median) | Distance / constant step | Creature: APPROACH decisions | Creature: cycles, all acts |
|---|---|---|---|---|
| 30-60 (12 976) | 7 | 16 | 2 | 13 |
| 60-100 (2 837) | 13 | 25 | 4 | 27 |
| all | 7 | 17 | 3 | 15 |

The model reaches contact in 99.4% of cases (0.6% lose the target first). Correlation with the real number of cycles to contact: 0.64 for the model, 0.48 for distance / constant step; with the real number of APPROACH decisions: 0.50 and 0.46. The distance bin 100-150 had too few cases (under 20) to report.

## Analysis
- **It works as a relative estimate.** More distant targets take more steps in the model, and the ordering tracks reality better than the constant-step baseline. That is what valuing a far apple needs: near food worth more than far food.
- **Not yet as an absolute time.** The model needs 7 APPROACH steps where the creature took 3 APPROACH decisions and 15 cycles; they are different quantities (the creature mixes other acts, which also move it, and its speed changes with arousal). The constant step is a weak baseline (2.7 is the one-step mean; in the real runs the later steps are about 4.5), so "better than the baseline" is a low bar. To turn "k steps" into a discount, the scale of k has to be settled.
- **Data limit.** The creature almost never approaches for long, so the model's 5-to-15-step rollouts, which this idea relies on, cannot be compared with reality; they are extrapolation from 1-step training. A collection run in which the creature is made to approach (or a planner in the loop) would test it.
- **Not tested:** whether valuing food this way ranks far and near food as the creature should; and the contact flag threshold.
