# Report: the approach-commitment data and long rollouts of the scene models v5 and v6

Epic #139 · Pre-registration: [`docs/experiments/a6_long_rollout_v5_recipe.md`](../experiments/a6_long_rollout_v5_recipe.md) (committed before any rollout was run) and, for the data checks, [`docs/experiments/a6_approach_recipe.md`](../experiments/a6_approach_recipe.md) (P1-P5) · Data: `ml/data_a6_approach` (CCAD, 3 densities x seeds 20100-20107, 5 creatures per trial, approach commitment 0.5, corrected perception) · Code: `analysis/diagnostics/a6_approach_checks.py`, `a6_long_rollout_v5.py`, `a6_long_rollout_v5_figure.py` · Raw output: `docs/reports/a6_approach_checks_output.txt`, `docs/reports/figures/a6_long_rollout_v5/long_rollout_output.txt`, `results.json`, `results_per_creature.json`, `approach_checks.json` · Written 2026-12-17.

The a6_collect2 offline test (trial 8, seed 20507) was not read. a6_collect2 was read only for its train trials 1-6: the constant-step baseline and the run lengths quoted for comparison. Everything else about a6_collect2 is quoted from its report.

## Purpose
1. Read the approach-commitment run with the checks P1-P5 of its recipe, now in the corrected world.
2. Roll the scene models v5 and v6 (three seeds each) APPROACH by APPROACH along the long approaches the real creature made, and measure the target's distance, the predicted contact and the loss of the target against two baselines, with v3 and v4 as reference rows. This is descriptive: nothing is scored as pass/fail and nothing here chooses between v5 and v6.

## Assumptions
- **Data.** 24 trials, 120 creatures, 2,812,976 decisions. Trials ran for 30 minutes (a6_collect2: 60), so long-lived creatures are cut off: 19 of the 40 dense creatures were still alive at the cap.
- **Runs (P1, rollout rows).** A run is a maximal sequence of APPROACH decisions of one creature on consecutive cycles with the same target object. The P1 counts use `decision_steps.target_key`. The rollout uses the v5/v6 builder's transitions with the target in slot 0. Both give 49,435 runs of 10 or more.
- **Forced cycles and commitments (P2).** A forced cycle is `executed_source = OTHER_CANDIDATE` with APPROACH. When the arbiter itself picks the committed APPROACH the cycle is logged as CHOSEN or VALUE_OF (`FullAppraisal.enforceApproachCommitment` only replaces a different pick), so a commitment cannot be read from its forced cycles alone. A first reading that did so put 45% of commitment ends in an unexplained "other" class, and almost all of those were the arbiter continuing the same approach. The unit used here is therefore the **committed run**, a run that holds at least one forced cycle. Its end is read from the next decision: contact, target left the candidate list, maximum (40 decisions or more), or no next decision.
- **Rollout (recipe).** Each model starts from the scene at the start of a run and applies APPROACH on slot 0 at every step. It feeds back its own predicted scene, drives and history, keeps the first cycle's sense flags (v5/v6), and zeroes a slot it drops. The target's distance keeps being rolled after the model drops the target, as in the pilot script. Long runs are rolled 47 steps and medium runs 9. v3 and v4 read scenes from the old builder; the script asserts that both builders give the same rows, objects and slots on all 24 trials.
- **Constant step.** 3.71 units per APPROACH: the mean one-step reduction of the target's distance on 119,177 APPROACH rows of a6_collect2 train trials 1-6 where the target is farther than 30 units and still present. The pilot's value in the old world was 2.70.
- **Reading.** Each value is a per-creature mean, then the mean over creatures, per seed. The tables show the mean over seeds and the range of the per-seed values. Paired differences use the seed-averaged per-creature values, with a 95% interval from 5,000 resamples of the creatures. **All 120 creatures contribute to every metric below**, including step 15 and the contact metrics. Following the v5 report, a difference is described as "larger than the seed range" or not; neither is a rule.

## Hypothesis
Neither recipe states one: both measure.

## Results

### The approach-commitment data (P1-P5)
| # | Result |
|---|---|
| P1 | Runs of at least L consecutive APPROACH decisions on the same target (L = 1, 2, 3, 5, 10, 20, 30, 40): **269,908 / 110,285 / 94,393 / 78,887 / 49,435 / 12,196 / 7,537 / 2,784**; longest 47. By density, runs of 10 or more: dense 32,411, mid 12,711, sparse 4,313. Per trial 331-5,383 (median 1,314). All 120 creatures have at least one. a6_collect2 train trials 1-6 (no device): 173,111 / 10,571 / 828 / 8 / **0** for L = 1, 2, 3, 5, 10; longest 6 |
| P2 | Forced cycles: **30.2%** of all decisions (dense 32.7%, mid 27.9%, sparse 21.4%) and 63.3% of APPROACH decisions. Executed sources: CHOSEN 1,824,371, OTHER_CANDIDATE 849,803, VALUE_OF 138,802. 102,278 committed runs (median length 9, mean 11.4). Ends: **contact 95,290 (93.2%)**, target left 4,745 (4.6%), maximum 2,212 (2.2%), no next decision 31. Of the 49,435 runs of 10 or more, 49,350 hold forced cycles; they end in contact 45,102, maximum 2,212, target left 2,027, no next decision 9 |
| P3 | Targets of committed runs: cactus 52.0%, gray apple 19.6%, aloe 12.6%, green 7.9%, red 7.8%. Of runs of 10 or more: cactus 39.0%, gray 22.9%, aloe 16.3%, green 10.9%, red 10.9%. Of forced cycles: cactus 31.1%, gray 25.1%, aloe 18.5%, red and green 12.6% each. Each type ends in contact in 87-97% of its committed runs (cactus 96.5%, gray 91.0%, aloe 89.9%, red 87.5%, green 87.3%) |
| P4 | Cycles per creature, mean (median, range): dense 43,896 (53,490, 6,000-54,291; 21 of 40 died before the cap), mid 18,850 (12,770, 5,200-54,276; 39 died), sparse 7,578 (6,690, 4,760-13,380; all died). a6_collect2 (its report, all trials, 60-minute cap): dense 19,392, mid 9,086, sparse 7,482. EAT decisions per 1,000 cycles: dense 46.6, mid 32.0, sparse 23.8 (EAT 4.0% of all decisions; a6_collect2 2.6%). Cactus is the eaten object in 9.5% (dense), 21.4% (mid) and 38.0% (sparse) of EAT decisions (a6_collect2 pooled: 27.4%). APPROACH is 47.7% of all decisions (a6_collect2: 16.2%) |
| P5 | Decisions at hunger >= 4 / >= 6: dense **4.5% / 1.0%**, mid **18.3% / 4.0%**, sparse **34.6% / 11.0%**, all 11.4% / 2.9%. a6_collect2 train trials: dense 16.3% / 4.4%, mid 22.9% / 7.3%, sparse 28.9% / 9.8% |

### Long rollouts
![Long rollouts](figures/a6_long_rollout_v5/long_rollout.png)

Rows: 49,435 long runs (median length 15, longest 47) from 120 creatures. 45,112 of them end in contact, 2,228 at the maximum, 2,086 with the target gone and 9 otherwise. The runs still going at steps 10, 12 and 15 number 43,996, 34,000 and 21,842. There are 44,953 medium runs (3-9 decisions, target farther than 20 at the start), also from 120 creatures.

**Distance error of the target** (units; mean over the 120 creatures, seed range in brackets):

| steps | 1 | 2 | 3 | 5 | 8 | 10 | 12 | 15 |
|---|---|---|---|---|---|---|---|---|
| nothing changes | 3.25 | 6.56 | 9.80 | 16.22 | 25.84 | 32.27 | 38.42 | 47.06 |
| constant step | 1.09 | 1.95 | 2.77 | 4.39 | 6.80 | 8.43 | 9.79 | 11.27 |
| v3 (old scenes) | 1.46 [1.23, 1.87] | 3.07 [2.77, 3.56] | 4.94 [4.77, 5.20] | 8.82 [8.07, 9.29] | 15.75 [13.76, 17.13] | 20.45 [17.77, 22.39] | 24.81 [21.49, 27.25] | 32.97 [28.62, 36.42] |
| v4 (old scenes) | 2.16 [1.43, 3.30] | 4.03 [2.88, 6.09] | 5.83 [4.65, 7.74] | 9.91 [8.21, 10.91] | 17.14 [14.40, 20.10] | 21.67 [18.15, 26.32] | 25.93 [21.38, 31.89] | 33.40 [26.30, 41.54] |
| **v5** | 0.81 [0.73, 0.93] | 1.47 [1.35, 1.65] | 2.40 [2.22, 2.62] | 4.60 [4.39, 4.87] | 8.07 [7.92, 8.34] | 10.81 [10.68, 11.00] | 14.41 [14.16, 14.65] | 21.55 [19.83, 22.75] |
| **v6** | 0.80 [0.72, 0.88] | 1.43 [1.28, 1.59] | 2.30 [2.13, 2.56] | 4.40 [4.07, 4.85] | 7.65 [7.07, 8.30] | 10.20 [9.33, 10.89] | 13.58 [12.00, 14.48] | 20.64 [16.99, 23.92] |

**Contact and target loss** (contact metrics on the 45,112 runs ending in contact; mean over the 120 creatures, seed range; per-seed values in `results.json`):

| | v3 (old scenes) | v4 (old scenes) | v5 | v6 |
|---|---|---|---|---|
| Predicts contact within 47 steps | 0.74 [0.21, 1.00] | 0.47 [0.20, 1.00] | 0.95 [0.86, 1.00] | 0.90 [0.85, 0.99] |
| First predicted contact within 3 steps of the real one | 0.10 [0.07, 0.13] | 0.04 [0.01, 0.08] | **0.64 [0.55, 0.70]** | **0.70 [0.64, 0.77]** |
| False early contact (before step 5) | 0.44 [0.00, 0.69] | 0.26 [0.00, 0.77] | 0.08 [0.00, 0.13] | 0.04 [0.00, 0.11] |
| Predicted minus real contact step, mean | +0.2 [-12.0, +23.7] | +11.4 [-12.9, +23.7] | -1.5 [-3.4, +2.3] | +0.0 [-3.0, +1.6] |
| Median predicted / real contact step, per seed | 48, 4, 4 / 14 | 3, 48, 48 / 14 | 13, 13, 12 / 14 | 12, 14, 13 / 14 |
| Target gone at the real contact step | 0.79 [0.79, 0.80] | 0.79 [0.77, 0.79] | 0.14 [0.13, 0.15] | 0.14 [0.13, 0.15] |
| Medium runs: still-there agrees with the real one | 0.21 | 0.21 | 0.96 | 0.96 |
| Medium runs: predicted still there (real 0.956) | 0.19 | 0.19 | 0.99 | 0.99 |

(The medium-run rows vary by at most 0.004 across seeds; 48 means no contact predicted within 47 steps.)

**Paired differences, 120 creatures** (difference, 95% interval; seed range = the wider of the two rows'):

| Contrast | Numbers |
|---|---|
| v6 - v5, distance | step 1 -0.01 [-0.02, -0.00]; 3 -0.10 [-0.13, -0.07]; 5 -0.20 [-0.27, -0.13]; 8 -0.42 [-0.55, -0.30]; 10 -0.62 [-0.78, -0.46]; 12 -0.83 [-1.07, -0.60]; 15 -0.91 [-1.34, -0.56]. Every interval excludes 0 and **every difference is smaller than the seed range** (0.19 at step 1 to 6.9 at step 15) |
| v6 - v5, contact | within 3 steps +0.058 [0.048, 0.068]; early contact -0.047 [-0.050, -0.043]; predicts contact -0.049 [-0.053, -0.045]; signed error +1.48 [1.24, 1.71]; target gone at contact -0.005 [-0.008, -0.003]; medium agreement -0.001 [-0.002, -0.000]. All smaller than the seed range |
| v5 - constant step | steps 1, 2, 3: -0.28 [-0.30, -0.26], -0.48 [-0.52, -0.44], -0.37 [-0.43, -0.31] (v5 better; at steps 1-2 by more than the seed range, at step 3 not); step 5 +0.21 [0.09, 0.32] (within the seed range); steps 8, 10, 12, 15: +1.27 [1.07, 1.47], +2.38 [2.11, 2.64], +4.62 [4.22, 5.04], +10.28 [9.43, 11.22] (constant step better, larger than the seed range) |
| v6 - constant step | steps 1, 2, 3: -0.29 [-0.31, -0.27], -0.52 [-0.57, -0.48], -0.47 [-0.54, -0.40] (v6 better, larger than the seed range); step 5 +0.01 [-0.14, 0.15]; steps 8, 10, 12, 15: +0.85 [0.60, 1.12], +1.76 [1.43, 2.10], +3.79 [3.29, 4.27], +9.37 [8.61, 10.19] (from step 10 on larger than the seed range; at step 8 not) |
| v5 / v6 - nothing changes | -2.4 to -25.5 (v5) and -2.4 to -26.4 (v6) units across steps 1-15; every interval excludes 0 by far |
| v3 - v5 / v4 - v6 | distance +0.65 to +11.4 / +1.4 to +12.8 units; within 3 steps -0.54 / -0.66; target gone at contact +0.65 / +0.65; medium agreement -0.75 / -0.75 |

## Analysis
- **The device produced the long approaches it was built for.** It yielded 49,435 runs of 10 or more APPROACH decisions on the same target, where a6_collect2 had none (its longest is 6), and every creature contributes. 93% of committed runs end in contact, so the long runs are almost all successful approaches (selection caveat, below). Its side effects are large: APPROACH rises to 47.7% of decisions (16.2% in a6_collect2), and forced cycles are 30% of all decisions.
- **Survival, feeding and hunger move together but are not comparable cleanly.** Dense and mid creatures live longer here than in a6_collect2 (dense 43,896 cycles against 19,392, and 19 of 40 dense creatures are still alive at the 30-minute cap) and make more EAT decisions. In dense and mid, fewer decisions are made at high hunger (dense 4.5% at hunger >= 4 against 16.3%); sparse has slightly more (34.6% against 28.9%). The seeds, the time cap and the creature's act mix all differ from a6_collect2, so these are descriptions; the device's effect on survival is not tested here.
- **v5 and v6 on long rollouts.** Both track the target's distance much better than v3/v4 and far better than "nothing changes". Against the constant step (3.71 units per APPROACH), they are better for the first 3 steps, level at about 5 steps, and fall behind from 8 steps on. At 15 steps their error is about 21 units against 11. They predict contact well: in 64% (v5) and 70% (v6) of runs the first predicted contact is within 3 steps of the real one. The median predicted step (12-14) is close to the real one (14), and false early contact is rare (4-8%). They lose the target before the real contact in 14% of runs. On medium runs they almost always keep the target (99% predicted still there against 95.6% real). Their agreement there (0.96) is therefore about what answering "always still there" would give (0.956): the medium runs here do not test target loss, because with the device most of them also end in contact.
- **v6 against v5.** v6 is slightly better on every long-rollout metric. The paired intervals exclude 0, but **every difference is smaller than the seed range**: v6 is about 0.1-0.9 units closer on distance and 6 points better on contact within 3 steps, with seed ranges of 0.2-6.9 units and 15 points. One seed of each model behaves differently from the other two on contact. v5 seed 0 predicts contact late (signed +2.3, no contact in 14% of runs), while seeds 1 and 2 predict it early (-3.2, -3.4). v6 seed 0 predicts it early (-3.0, early contact 11%), while seeds 1 and 2 are slightly late (+1.4, +1.6). The seed-averaged signed error near 0 hides these opposite biases. Per the recipe, no rule is applied to choose between them.
- **v3 and v4** on the corrected world, as in the v5 report, are far behind. Their seeds disagree completely on contact: one seed never predicts it, while the others predict it within 3-4 steps. They lose the target in 79% of long runs and in about 80% of medium runs. These models were trained in the old world on the old builder's scenes.
- **Limits.** The long runs are conditioned on an approach that reached the target in 91% of rows (45,112 of 49,435), because the device forces the approach until contact. The contact numbers say nothing about approaches that would fail, and the target-loss numbers on medium runs are dominated by the base rate. These forced approaches lie outside the training distribution of v5 and v6. The rollout keeps the first cycle's sense flags for up to 47 steps, although in reality the flags change as the creature approaches. The distance keeps being rolled after a model drops the target. Runs of one creature overlap in time and objects, so the creature is the unit of the intervals. The three seeds of each model give a wide spread on the long-horizon metrics. No pass/fail rule, no cutoff and no choice between v5 and v6 is made here: that rule is written with the researcher.
