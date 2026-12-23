# Independent review: the a6 scene world model and its offline evaluation (epic #139, branch `feature/a6-planner`)

Reviewer: Claude Opus 5.5, adversarial and independent (I took no part in the work). Date 2026-12-09. Scope: the plans and design note, the transition data, `ml/scene/*`,
the three a6 reports, their results JSONs and the diary entry. Nothing in the repo was changed except this file. My scripts and outputs are in
`/private/tmp/a6_review/` (`baselines.py`, `model_checks.py`, `far_near_rows.py` + `far_near_stats.py`, `far_obj_rows.py`, `verify_window.py`, `lag.py`,
`ood_roll.py`, `recompute.py`). Every number below that does not cite a results JSON comes from one of those scripts, run on validation trial 7.
I did **not** open trial 8 for v4. That is the researcher's call.

**Verdict in two sentences.** I found no leakage and no sign that anyone deliberately tuned the work toward a result. Model inputs are strictly past, and all normalisation, tables and constants are fitted on train. The conclusions are still flattered by the evaluation design: weak baselines, subsets chosen because the creature succeeded, and no confidence intervals. Against a fair baseline (a gradient-boosted model on the same per-slot inputs), the model's advantage disappears, and its far-vs-near advantage is within noise.

---

## 1. Findings, ranked

### F1. MAJOR: a simple learner on the same inputs matches or beats v3 on almost every headline number
**What.** The reports compare the model only with "nothing changes" (copy) and with a table keyed by (act, is-target, type, contact). That table has no distance and no history. Neither baseline answers the question "is a learned whole-scene model needed?".
**Evidence** (`baselines.py`). The baseline is `HistGradientBoosting`, fitted on 400 k rows of the **train** trials. Its features are the slot's own (act, is-target, type, contact, distance, sin, cos, slot count, prev act, h, prev Δh). It gets **no scene context**. It is scored on validation trial 7 with the same masks as `a6_scene_offline.py`.

| Question | copy | table | v3 | GBM |
|---|---|---|---|---|
| presence AUC, all slots | n/a | 0.669 | 0.958 | **0.961** |
| presence AUC, EAT on food | n/a | 0.508 | **0.994** | 0.992 |
| target distance MAE, APPROACH / AVOID / ESCAPE | 3.30 / 2.79 / 5.39 | n/a | 2.33 / 2.17 / 6.09 | **2.05 / 1.93 / 5.61** |
| other slots' distance MAE | 1.79 | n/a | 1.82 | **1.75** |
| Δh MSE hunger / sleep / pain / tedium (×1e-5) | 50 / 8.7 / 227 / 99 | 33 / 8.6 / 189 / 10 | 5.7 / 3.9 / 142 / 0.6 | **5.4 / 3.7 / 138 / 0.32** |
| same, GBM + `cycle % 20` vs v4 (hunger / sleep) | n/a | n/a | v4: 2.1 / 1.5 | **1.8 / 1.1** |

GBM is also the only learner that beats copy on the other slots. So "WANDER's random turn makes the other objects unpredictable" (report, Analysis) is not quite right: about 0.04 units of that error can be predicted.
**Caveats.** The GBM geometry model was fitted with an L1 loss, which matches the MAE metric (v3 uses Huber on standardised targets). One seed. No hyperparameter search.
**Consequence.** No experiment so far shows that the whole-scene design (DeepSets context, design note §0 point 1) adds anything: the context has never been ablated.
**Cheapest fix.** Add the GBM row and a "context zeroed" v3 to every table. Keep the neural model only where it beats a per-slot learner by more than the variance across seeds.

### F2. MAJOR: the EAT-on-food presence headline (0.994 vs 0.508) is one bit of history
`model_checks.py`, `baselines.py`: the single rule "the previous act was EAT" gives AUC **0.984** on the 6 161 EAT-on-food targets. Shuffling the history inputs across rows drops v3 from 0.994 to **0.552**. Within that subset every key of the table is constant (EAT, target, food type, contact), so by construction the table cannot rank anything, and 0.508 is a coin flip. The report says the jump is "probably because eating takes several cycles ... not tested". It is now tested, and that is the reason. **Fix:** report a table keyed on the previous act as well.

### F3. MAJOR: the hunger "rhythm" is the decision-cycle counter, and v4's transformer relearns a timer
`lag.py` on raw trial 7: **88% of hunger steps fall at `cycle % 20 == 19` and 12% at `== 0`**. A one-line rule, "+0.0297 when `cycle % 20 == 19`, else 0", gives a non-EAT hunger MAE of **0.00037**. The comparison values are v4's 0.0007 on SLEEP cycles and copy's 0.0015. The rule's recall is 88% and its false-alarm rate 12%; v4 reaches 91% and 9%.
v4 was motivated correctly, because a real rhythm exists. The remedy, though, is a 117 k-parameter model that infers a phase which the Java side knows exactly. Three further costs: tedium got worse (MSE 1.1e-5 against v3's 6e-6, `results_v4.json`), the rhythm is a simulator artefact that the report calls physics, and v4 has the out-of-distribution risk described in F6.
**Fix:** give the model the phase as an input, or state the timer as a known rule. Drop the claim that the model "learned the clock".

### F4. MAJOR: the far-vs-near advantage is within noise, and the hand-formula baseline was weakened by its step constant
Per-pair rerun (`far_near_rows.py`, which reproduces the report's 82.59% / 82.89%), then `far_near_stats.py`:
- **Creature-level bootstrap** (15 creatures, 5 000 resamples), model accuracy minus "nearer": hard pairs **+1.7 pts, 95% CI [-1.4, +5.0]**; all pairs **-0.3 [-1.4, +1.0]**. On the hard pairs (36% of them), when the model disagrees with "nearer" it is right **52%** of the time. Five dense creatures supply 5 937 of the 6 281 hard pairs.
- **The hand formula depends on `STEP`, and 4.5 is close to its worst plausible value.** Hard-pair accuracy falls as the step grows (2.7: 74.3%; 4.5: 63.0%; 6: 54.4%; 10: 39.0%). With the train-fitted constant step of 2.7 that the far-object script itself uses, the same formula scores **83.2% on all pairs** (the best of every rule) and **74.3% on hard pairs** (model 75.1%). `STEP = 4.5` and `TYPE_VALUE` were both read off **validation** (`a6_scene_far_near.py:26-27`). That is a minor leak into a baseline, and here it worked against the baseline.
- The ground truth is the policy's choice, "first apple eaten within 60 cycles". It is selected on success and partly forced by `TARGET_DISTANCE` (the report says so).

**Consequence.** "The best of the four rules in the case that matters" (report, In short) is not supported.
**Fix:** use train-fitted constants for every baseline, report creature-level CIs, and add "nearer + bearing" (dist + 0.1·|angle| gives 74.1% on hard pairs).

### F5. MAJOR: the far-object results are conditioned on success, and the strict test favours the trivial baseline
- B selects APPROACH decisions **whose target the creature actually reached within 60 cycles** (`a6_scene_far_object.py:123-144`). On that set the model "reaches contact 99.4%".
  Without that filter (`ood_roll.py`), I took APPROACH decisions on red or green apples at distance 60-150 and rolled 30 steps. v3 and v4 both reach contact in **59%** of cases and **lose the target in 41%**.
  `a6_scene_far_near.values` ignores `gone`, so a lost target is silently valued at γ^41·E instead of 0.
- Test A: the constant step has the lower per-run MAE at all three steps (2.16 / 2.35 / 3.38, against the model's 2.32 / 2.96 / 4.05, n = 77, from `a6_far_object/results.json`). "The model reproduces how fast the distance really shrinks" is true only of the mean.
- **What held:** the model's k correlates better with real cycles to contact than distance does: Spearman 0.75 vs 0.56; Pearson difference +0.16, creature bootstrap 95% CI **[0.14, 0.20]**. Bearing does not explain the gap: a leave-one-creature-out linear model on (d0, |angle|) gives 0.48.
  But a leave-one-creature-out linear model on (d0, |angle|, type, h, prev act) reaches 0.62 / 0.73, and a GBM 0.69 / 0.77. The edge comes from the drives and the history, which also carry the *policy*: whether the creature keeps approaching. It is not clean evidence about dynamics.

### F6. MAJOR: long rollouts run out of distribution, and contact onset is weak
The training data contain no run of 8 or more consecutive APPROACHes (`results.json`: runs ≥6 = 7, ≥8 = 0). The far-near test still rolls **v4** for up to 40 APPROACH steps, which fills its 24-token window with a pattern it has never seen. Nothing validates that.
One-step contact onset (APPROACH on a target not yet in contact, 55 739 rows, onset rate 4.1%): AUC 0.987, against 0.975 from distance alone. At the 0.5 threshold that the rollouts use, **recall is 58% and precision 74%**. Overall contact accuracy is 0.987 for the model and 0.985 for copy (`results_v3.json`). The reports never show the contact flag, yet EAT availability and k both depend on it.

### F7. MAJOR (process): the pre-registered rule was dropped after it failed, and v2 just crossed its threshold
Rule G (`git show 3e5c02a:analysis/diagnostics/a6_scene_offline.py`, lines 8-11): model ≤ 0.8 × copy on moving targets, and not worse than copy on the other slots.

| | v1 | v2 | v3 | v4 |
|---|---|---|---|---|
| moving-target ratio | **0.84** (fail) | 0.788 (just under) | 0.763 | 0.746 |
| other slots vs copy 1.793 | 2.01 (fail) | 1.91 (fail) | 1.815 (fail) | 1.789 (first pass) |

The rule was committed in the same commit as the first results, so git cannot show that it was "fixed before the numbers were read". The geometry standardisation in v2 is a principled fix: the loss scales really were about 40× apart. It still came *after* G failed and moved G across 0.8. The pass/fail framing was then dropped. The reports stay candid about the geometry, which mitigates this.
**Fix:** for the next stage, pre-register in a separate commit before training, and have the researcher review it.

### F8. MAJOR (statistics): the effective sample is 15 creatures, and there are no intervals anywhere
Validation is **15 creatures** (5 per density, one life each, no cycle gaps). Dense supplies 433 932 of the 567 022 rows (77%). Test is the same. Every n in the reports counts rows, slots or pairs (1.27 M slots, 20 000 pairs), and no CI is given anywhere. There is one training seed per version (`ml/checkpoints/a6_scene_v3_seed1/` exists and is empty). Results are pooled across densities without stratification. My creature-level bootstraps are in F4 and F5, plus APPROACH target distance model minus copy **-0.96 [-1.17, -0.88]**, which holds in all 15 creatures.

### Minor
- **m1. Not reproduced:** "after EAT hunger rebounds +0.016" (report Assumptions, diary 12-05). The mean Δhunger on rows after an EAT is **+0.0003** (+0.00007 after an actual bite, 5% > 0.01). The other two inertia claims reproduce: SLEEP → sleep -0.0040, ESCAPE → pain -0.0136.
- **m2. Duplicate percepts.** 12% of (creature, cycle, object) groups list the same object two or more times in one candidate set (raw `decision_percepts`, dense t7: 141 947 of 1 185 501). Their distances differ by 2-6 units on average, which is about one step of motion. `data.py:30` keeps the first in file order: the lowest rank, and the nearest copy 96% of the time. That puts label noise of the size of the signal on the geometry. Cause unverified (stale and fresh eye frames?).
- **m3. The contact-ranking check (report §4) cannot separate the model from the table.** The train table keyed by (EAT, type, contact) yields the same per-type means: actual -0.1588 green, -0.0784 red, reproduced from raw. It also averages a counterfactual over all contact moments, while the "actual" average covers EAT moments only.
- **m4. Target vanish rate.** The design note §4 says 21-25% "for every act". Measured: EAT **37%**, ESCAPE **36%**, the rest 22-26%.
- **m5. Presence table.** Distance alone ranks presence at AUC 0.679, which already beats the table's 0.669. The baselines were fixed in the design note before any results, so they are not post-hoc, only weak.
- **m6. Rollout scores** are restricted to rows where the *model* kept the next target (73% / 57%), which is selection on the model's own output. Copy is scored on the same rows. The y-axes of `rollouts.png` are truncated (0.75-0.925), which exaggerates the gaps visually.
- **m7. Drive lag.** The effect of SLEEP on the sleep drive arrives one transition late, through the actor pipeline. It is real in this data, but nobody has checked whether it is stable under other load (Pi, CCAD). A depth-1 planner cannot see SLEEP's benefit.
- **m8. Test hygiene.** Trial 8 was opened cleanly for v3 (checkpoint 12-05; `test.npz` built 12-08 23:25). v4 was designed after that look, which showed the same hunger weak spot. Impact is low, because v3 scores the same on validation and test (presence AUC 0.958 / 0.967, APPROACH 2.33 / 2.23).
- **m9. Code.** `trial_id = hash(tag)` (`data.py:114`) depends on PYTHONHASHSEED, so ids differ between preparations; equality within one file still works. `values()` ignores `gone` (see F5). `contact_ranking` and the dh table use `argmax(is_t)` and fall back to slot 0 when there is no target. `swap_target`, `roll_batch`, `push_history`, `lookup` and the `typ + 1` key shifts all checked correct.
- **m10. Java.** `transitionRows` only appends to the existing batch. The flag requires `focalDriveEnabled` (`LearningSettings.java:515`), so `cycleLevels` cannot be null. `recordOutcome` uses a fire-and-forget `tell`. I found no hot-path blocking. One `ArrayList` is allocated per cycle even with logging off, which is negligible. `cycle_outcomes` is not used by the model (unverified).

## 2. What held up under my attempts to break it
- **No leakage in the inputs.** I rebuilt `h`, `dh`, `tkey` and all 24 lags of `hist_action` / `hist_dh` from raw parquet for 3 000 random validation rows (`verify_window.py`) and found **0 mismatches**. The history is strictly past (lag 1 = h_t - h_{t-1}). `h` is read from the emotional stimulus before act t is chosen (`FullAppraisal.java:277-346`). There are no cycle gaps within a creature.
- **Splits are by seed everywhere.** `dh_std`, `geo_std` (`train.py:31-35`), the baseline tables (`tables(tr)`) and the constant step (`far_object.py:86`) are all fitted on train only.
- **Checkpoint selection on validation does not inflate the numbers:** v3 on test matches v3 on validation, or is slightly better.
- **Presence probabilities are well calibrated:** every decile is within 0.023 of the observed rate, Brier 0.063.
- **The model beats copy on target distance** in all 15 creatures (F8). Its time-to-contact ordering beats distance alone (F5).
- **Reproduced from raw:** 4 030 399 / 567 022 / 701 271 transitions; APPROACH → APPROACH on the same target 8.6%; hunger step +0.0297, gaps 78% exactly 20 and 97.5% within one cycle; EAT green -0.1588, red -0.0784; 911 cactus EATs; constant step 2.70; far-near 82.6% / 82.9%.
- The history inputs in v3 are principled: the one-cycle lag in the drives is real (m7). The +0.0015 drift retraction was handled properly, and the reports are frank about the geometry and hunger weak spots.

## 3. "Are we hacking the training to get the results we want?"
**(a) Selection on validation and iteration history: some, with little numerical impact.**
- Against: four architectures were chosen in turn on validation. v2 pushed G across its threshold. The pass/fail rule was dropped after G failed. v4 was designed after the trial-8 look.
- For: every change has a mechanism that I verified (loss scales about 40× apart, a real one-cycle drive lag, a real timer). v3 holds on the untouched seed. Validation is used to pick checkpoints, but 12 epochs on 100 k rows inflates nothing measurable.
- Not hacking, but goalpost drift.

**(b) Leakage: none in the model.** The only leak sits in the far-near baselines (validation-read `TYPE_VALUE` and `STEP`), and in practice it hurt the baseline.

**(c) Metric and baseline choice: this is where the conclusions are inflated.**
- **Strawman baselines.** Copy; a table without distance or history; a constant step of 2.7 compared with real later steps of about 4.5; a hand formula given a step that weakens it.
- **Subsets chosen on success.** B, "the creature reached contact"; far-near, "an apple was eaten within 60 cycles".
- **Measures that cannot discriminate.** The table cannot rank inside the EAT-on-food subset (AUC 0.508). Contact ranking against the table.
- **No intervals.**

None of this looks deliberate. Most of the baselines were fixed in the design note before any results, and the reports record their limits. But three headline claims do not survive a fair baseline: "clearly better than the baselines" (F1), "best rule when the better apple is farther" (F4), and "reaches contact 99%" (F5). **Answer: not hacked, but flattered.** Read the current evidence as: a learnable transition structure exists, and the planner's value signal is so far indistinguishable from "go to the nearer apple".

## 4. The three gaps to close next
1. **A fair comparison table before any more architecture.** Add a GBM (or MLP) on the same per-slot features, v3 with the scene context zeroed, v3 with the history shuffled, and phase as an explicit input. Use at least 3 training seeds. Give creature-level bootstrap CIs, stratified by density and hunger. This decides whether a neural whole-scene model is needed at all.
2. **Validate long rollouts on data that contain them.** Collect data with sustained approaches: a forced-approach run, or the planner in the loop. Measure 5-20-step error, target loss and contact-onset recall, and decide how "gone" and an uncertain contact enter V. Right now k comes from out-of-distribution extrapolation, and 41% of real far-food rollouts lose the target.
3. **An outcome test of the value, not agreement with a policy whose decisions are about half random (design note: 36% uniform draws by an abstaining operant, plus 15% epsilon).** Pre-register a closed-loop comparison (depth-1 or option planner against `a3_kal`, or a controlled two-apple scene) in a commit before running it. Then open trial 8 once for whichever model goes forward (v4 or a phase-input v3).
