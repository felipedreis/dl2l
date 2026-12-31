# Recipe: training data that covers the drive space (a6_collect3), model v7, and its test

Epic #139 · Written 2026-12-28, before any run · **Approved by the researcher 2026-12-28** · Plan `docs/plans/a6-drive-coverage.md` · Background `docs/reports/a6_v6_cactus_note.md`

## 1. Why, and what this may bias
In `a6_collect2` hunger and tedium rose together: no row has hunger >= 6 and tedium < 2. v6 is wrong in those states. The reason to collect
again comes from a test result; the report must say so. The collection rule below does not use the planner, its states, or cactus.

## 2. The rule (fixed before collection)
Each creature starts with its drives drawn independently and uniformly, from a seeded generator. The limits are set in the simulation
configuration. The researcher approved these limits on 2026-12-28:

| drive | from | to |
|---|---|---|
| hunger | 0.18 | 6.0 |
| sleep | 0.18 | 6.0 |
| tedium | 0.18 | 7.0 |
| pain | 0.18 | 2.0 |

Death is at 7 (hunger, sleep), so no creature starts dead. Everything else is the design of `a6_collect2`: `a3_kal`, exploration 0.15,
three food densities, 5 creatures, transition log on.

## 3. Seeds
| set | seeds | use |
|---|---|---|
| pilot | 21000-21001 | coverage and rows per trial; not used for training |
| train | 21010-21015 | with `a6_collect2` trials 1-6 |
| validation | 21016 | offline gate |
| offline test | 21017 | stays closed |
| simulation test | 20900-20929 | never collected from |

## 4. Coverage check
Cells: hunger x tedium, each cut at 2, 4 and 6 (16 cells). The pilot reports rows per cell and fixes the number of seeds or creatures. The full
training set (old + new) passes when **every cell has at least 5,000 rows from at least 30 different creatures** (5,000 is a judgment,
not a statistical size). If it does not, the number of trials is raised; the rule of section 2
does not change.

## 5. Model
v7: the architecture, settings and 12 epochs of v6, seeds 0, 1, 2. Seed 0 is the one shipped, as for v6. No v6 file is changed.

## 6. Offline gate (before any simulation)
- **G1.** On the validation rows where the target is a cactus in contact, ask v7 for EAT. The world rule is that hunger does not fall. In every
  hunger x tedium cell with at least 100 rows, the mean predicted change of hunger is above -0.01 (v6 in the failing states: -0.07).
- **G2.** On `a6_collect2` validation trial 7, the squared error of each drive of v7 is not worse than v6 by more than the seed range of v6.
- Reported, not gating: the metrics of `a6_scene_v5_recipe.md` section 5.

The data of `a6_planner_v6_arbiter` is not used in the gate. If G1 or G2 fails, the result is reported and the study stops here.

## 7. Simulation test
The design of `a6_planner_v6_arbiter` unchanged: arbiter and planner v7, seeds 20900-20929, one creature, same nodes, both arms run again with one
image. Primary: cognitive cycles lived; food per 1000 cycles. Same reading rule.

**One round.** After this test there is no further change of data or model inside this study.

## 8. Assumptions
A creature that starts hungry is a fair training state, although it did not live its way there (its history window is empty at birth). Lives
that start high are shorter, so more trials may be necessary.

## 9. Pilot result (2026-12-28): the coverage goal is not met
6 trials (seeds 21000-21001), 30 creatures, 168,610 rows. Script: `analysis/diagnostics/a6_drive_coverage.py`.

| rows: hunger \ tedium | <2 | 2-4 | 4-6 | >=6 |
|---|---|---|---|---|
| <2 | 4,010 | 5,031 | 4,917 | 30,867 |
| 2-4 | 568 | 2,549 | 3,259 | 46,571 |
| 4-6 | 34 | 537 | 2,461 | 43,205 |
| >=6 | 0 | 0 | 81 | 24,520 |

The random start acts only at the start of a life. Tedium rises by 0.02 per cycle on APPROACH, AVOID, EAT and ESCAPE and by 0.05 on
OBSERVE (WANDER lowers it by 0.05), and reaches the maximum long before hunger grows; 82% of the rows are from cycle 1,000 or later.
More trials of this design cannot fill the empty cells. The full collection was not run.
