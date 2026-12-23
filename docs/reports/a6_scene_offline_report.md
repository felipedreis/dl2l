# Report: how well does a structured scene model predict the next cycle? (offline, validation trial 7)

Epic #139 · Design: [`jepa-worldmodel-design.md`](../plans/jepa-worldmodel-design.md) §5 · Data: `a6_collect` (HF `a6_collect/`) · Code: `ml/scene/`, `analysis/diagnostics/a6_scene_offline.py`, `a6_scene_figures.py`
Offline only: no Java, no simulator run. Trial 8 (the offline test) was opened **once**, after v3 was fixed and before any further change (section "Test" below). There is no pass/fail rule (decided with the researcher, 2026-12-07): each question is shown next to two simple baselines and read in words.

**In short.** (v3; v4 below adds the creature's last 24 cycles and learns the hunger rhythm.) Given the scene, the drives, the action and the creature's last step, the model is clearly better than the baselines on which objects stay, which actions they afford next, and what eating does to the drives (hunger, pain). It is not better than "nothing changes" for where the other objects move (mostly WANDER's random turn), and on cycles without eating it forecasts the average hunger change, which is not the most likely one (see Analysis).

> **Corrections after the independent review (2026-12-09)**, full text in [`a6_review_opus.md`](a6_review_opus.md). No leakage was found (inputs rebuilt from raw data, 3 000 rows, 0 mismatches; all constants fitted on train). The review changes how the results above should be read:
> - **The baselines are weak.** A gradient-boosted model on the same per-slot inputs, with no scene context, matches or beats v3 on most numbers in this report (reviewer's result, not yet re-run here). The whole-scene context was never ablated; "clearly better than the baselines" holds only against "nothing changes" and the table.
> - **EAT on food, AUC 0.994 against 0.508:** the rule "the previous act was EAT" alone gives 0.984, and the table cannot rank inside that subset (all its keys are equal). It is one bit of history.
> - **The hunger rhythm is the decision-cycle counter:** 88% of hunger steps fall at `cycle % 20 == 19` (verified here), and the one-line rule "+0.0297 when cycle % 20 == 19" gives 0.00037 on non-eating cycles against 0.0007 for v4. v4's transformer relearns a counter the creature has (its own cognitive cycle count). "v4 learned the clock" should read "v4 learned to find the counter's phase".
> - **Withdrawn:** "after EAT hunger rebounds +0.016 and pain falls -0.010". I compared each row with the overall mean of its current act, which includes EAT-after-EAT rows (mean -0.052). The mean hunger change after an EAT is +0.0003 (+0.0010 when the next act is not EAT), against +0.0015 otherwise. The SLEEP and ESCAPE inertia claims reproduce.
> - **No confidence intervals, and 15 creatures.** Validation has 15 creatures (5 per density, one life each); the counts above are rows, slots and pairs, not independent samples. One training seed per version.
> - **Process:** the pass rule G was committed together with its first results, v2 moved the geometry ratio just under its 0.8 threshold after v1 failed it, and the rule was then dropped; the changes had verified mechanisms, but the sequence is goalpost drift and should be pre-registered separately next time.

## Purpose
Before building any planner: can a model of the whole scene plus the drives predict one cycle ahead, and a few cycles ahead?

## Assumptions
- Scene = the creature's candidate set per cycle (`decision_percepts`), up to 12 object slots, the target first. Per object: type, distance, bearing, contact. Absolute position is not an input (the creature does not know it).
- Train = trials 1-6 of the three food densities (4.03 M transitions, 1.2 M sampled); validation = trial 7 (567 k). Split by whole seed. 41.8 k parameters, 12 epochs (about 4 minutes on the Mac).
- **Baselines.** *Nothing changes* ("copy"): every object stays where it is and the drives keep their value. *Table*: the mean over the train transitions, by action, target type and contact.
- Rollouts use the actions the creature actually took; an object predicted gone stays gone; new objects are never added.
- Three runs, in order, after seeing validation results: v1 (geometry loss too small), v2 (geometry targets standardised), **v3 (reported): v2 plus the recent past as input**, i.e. the creature's previous act and how its drives just moved. The drives have inertia: after SLEEP the sleep drive moves -0.0041 in the next cycle, after EAT hunger rebounds +0.016 and pain falls -0.010, after ESCAPE pain falls -0.015. The inertia belongs in the model, not in rewritten labels. v2 is shown as "without history".

![Architecture of the scene model](../figures/a6_scene_model/architecture.png)

## Results
"Reading" is the author's reading of the numbers next to the baselines.

**1. Where does the target object end up?** Error of the target's distance (units) and bearing (degrees), objects within 150.

| Act | Distance: model | nothing changes | Bearing: model | nothing changes | Reading |
|---|---|---|---|---|---|
| APPROACH | 2.3 | 3.3 | 2.1 | 1.8 | distance better, bearing slightly worse |
| AVOID | 2.2 | 2.8 | 6.2 | 7.1 | better |
| ESCAPE (rare) | 6.1 | 5.4 | 21.5 | 25.9 | distance worse, bearing better |
| WANDER (random turn) | 2.5 | 2.7 | 5.7 | 6.1 | about the same |
| SLEEP, OBSERVE (no movement) | 1.6, 1.3 | 1.4, 1.1 | 3.4, 1.7 | 3.2, 1.5 | slightly worse |
| EAT | 6.5 | 6.5 | 29.7 | 34.0 | about the same |

![Geometry by action](figures/a6_scene_offline/geometry.png)

**2. Does the object stay in the scene?** AUC (0.5 = coin flip, 1 = perfect); "nothing changes" always says yes and has no ranking.

| Case | Model | Without history | Table |
|---|---|---|---|
| any object (1.27 M) | 0.958 | 0.941 | 0.669 |
| target of an EAT on food (6 161) | 0.994 | 0.718 | 0.508 |

Reading: much better. The jump of EAT on food with history is probably because eating takes several cycles (a previous EAT on the same apple says it is about to be consumed); not tested.

**3. What does the act do to the drives?** Mean absolute error of the change of a drive.

| Case | Model | Table | Nothing changes | Reading |
|---|---|---|---|---|
| EAT, hunger | 0.0059 | 0.0614 | 0.0543 | much better |
| EAT, pain | 0.0220 | 0.0272 | 0.0385 | better |
| ESCAPE, pain | 0.0607 | 0.0788 | 0.0722 | better, noisiest case |
| WANDER, tedium | 0.0013 | 0.0137 | 0.0375 | much better |
| SLEEP, sleep drive (same cycle) | 0.0018 | 0.0028 | 0.0015 | about the same (its effect lands next cycle) |
| next cycle: after SLEEP, sleep | 0.0019 | 0.0072 | 0.0065 | better (without history 0.0052) |
| next cycle: after EAT, hunger | 0.0034 | 0.0277 | 0.0026 | not better than nothing changes (without history 0.0251) |
| next cycle: after EAT, pain | 0.0137 | 0.0161 | 0.0149 | about the same |
| next cycle: after ESCAPE, pain | 0.0529 | 0.0704 | 0.0704 | better (without history 0.0606) |
| hunger, non-eating acts | 0.0026 | 0.0028 | 0.0015 | **worse** than nothing changes, because it forecasts the average of a lumpy step (see Analysis) |

**4. At a contact moment, does the forecast rank eating food above avoiding it?** The model's mean forecast for EAT, over all contact moments of that object type in validation, next to what actually happened when the creature did EAT (change of hunger / pain; AVOID is about 0 everywhere, forecast and actual).

| Object | EAT hunger: model | actual | EAT pain: model | actual |
|---|---|---|---|---|
| GREEN apple | -0.159 | -0.158 | -0.002 | -0.001 |
| RED apple | -0.079 | -0.078 | 0.000 | 0.000 |
| GRAY apple | +0.001 | +0.002 | -0.002 | -0.001 |
| ALOE | +0.001 | +0.001 | -0.008 | -0.016 |
| CACTUS | +0.001 | +0.001 | +0.399 | +0.483 |

Reading: the ranking is right (green > red > gray for hunger; cactus hurts, aloe heals slightly) and the sizes match; the cactus pain is underestimated by about 17% (911 actual EATs).

![Presence, the drives after an act, afforded actions](figures/a6_scene_offline/presence_drives_affordances.png)

**5. Rolling the model 1-3 steps** (100 000 sampled starts; 73% and 57% still have the next target in the predicted scene at steps 2 and 3).

| Steps | Afforded (object, action) sets agree: model | without history | nothing changes | Right about which objects remain: model | nothing changes | Distance error: model | nothing changes |
|---|---|---|---|---|---|---|---|
| 1 | 0.91 | 0.89 | 0.82 | 91% | 79% | 1.9 | 2.0 |
| 2 | 0.91 | 0.90 | 0.81 | 92% | 75% | 2.8 | 3.3 |
| 3 | 0.91 | 0.88 | 0.81 | 91% | 74% | 3.4 | 4.4 |

![Rollouts](figures/a6_scene_offline/rollouts.png)

Cumulative hunger error is level with nothing changing at step 1 (0.0027 vs 0.0028) and better at steps 2 and 3 (0.0054 vs 0.0065; 0.0080 vs 0.0100); the sleep drive is better at every step.

## Test (trial 8, opened once)
The same evaluation on trial 8 (701 271 transitions; another seed, so another world), with the v3 model unchanged and the baseline tables fitted on the training trials. Nothing was changed because of these numbers. Validation (trial 7) first, test second:

| Question | Validation | Test |
|---|---|---|
| Does the object stay? AUC, all objects (table) | 0.958 (0.669) | 0.967 (0.669) |
| Does the object stay? AUC, EAT on food (table) | 0.994 (0.508) | 0.998 (0.503) |
| Distance of the target, APPROACH: model, nothing changes | 2.33, 3.30 | 2.23, 3.33 |
| Distance of the target, AVOID | 2.17, 2.79 | 2.11, 2.80 |
| Distance of the target, ESCAPE | 6.09, 5.39 | 5.99, 5.17 |
| Other objects (distance): model, nothing changes | 1.82, 1.79 | 1.76, 1.76 |
| Hunger, EAT: model, table, nothing changes | 0.0059, 0.0614, 0.0543 | 0.0050, 0.0627, 0.0562 |
| Tedium, WANDER | 0.0013, 0.0137, 0.0375 | 0.0012, 0.0136, 0.0372 |
| Sleep drive after a SLEEP | 0.0019, 0.0072, 0.0065 | 0.0018, 0.0072, 0.0065 |
| Hunger after an EAT (model, nothing changes) | 0.0034, 0.0026 | 0.0031, 0.0025 |
| Hunger on routine acts (model, nothing changes) | 0.0026, 0.0015 | 0.0026, 0.0015 |
| Afforded sets agree after 3 steps (model, nothing changes) | 0.905, 0.805 | 0.907, 0.807 |
| Right about which objects remain, 3 steps | 0.906, 0.740 | 0.909, 0.747 |

Reading: the results hold on a new seed; every comparison with the baselines points the same way as in validation, and the weak spots are the same (hunger after an EAT and on routine acts are not better than nothing changes; other objects' geometry is level with it). At contact the forecast of EAT again matches what happened for food (green -0.166 vs -0.163, red -0.081 vs -0.081, gray +0.001 vs +0.002). The cactus pain was **under**estimated in validation (+0.399 vs +0.483) and **over**estimated in test (+0.335 vs +0.294): with about a thousand EATs per trial it is noise around the right size, not a bias. The far-object test (`a6_far_object_report.md`) was run on validation only.

## v4: the creature's last 24 cycles as input (validation only)
Why: hunger rises in a fixed step every 20 cycles, a rhythm one step of history cannot show (see Analysis). v4 replaces the last act and the last drive change by a window of the last 24 cycles of the creature's own record, per cycle the act and how the drives moved, read by a small transformer (2 layers, 4 heads, learned positions) that hands 32 numbers to the same per-slot network as v3. 117 k parameters, same data and split, 12 epochs (about 9 minutes). Nothing from v1-v3 was removed. v4 was **not** run on trial 8.

![Architecture of the window model](../figures/a6_scene_model/architecture_v4.png)

| Question (validation) | Nothing changes | Table | v3 | v4 |
|---|---|---|---|---|
| Hunger, squared error of the change | 0.000504 | 0.000327 | 0.000057 | 0.000021 |
| Sleep drive, squared error | 0.000087 | 0.000086 | 0.000039 | 0.000015 |
| Pain, squared error | 0.002266 | 0.001886 | 0.001420 | 0.001327 |
| Tedium, squared error | 0.000988 | 0.000104 | 0.000006 | 0.000011 (worse) |
| Hunger on SLEEP cycles (mean absolute error) | 0.0015 | 0.0028 | 0.0026 | 0.0007 |
| Sleep drive after a SLEEP | 0.0065 | 0.0072 | 0.0019 | 0.0009 |
| Hunger after an EAT | 0.0026 | 0.0277 | 0.0034 | 0.0017 |
| Tedium on WANDER | 0.0375 | 0.0137 | 0.0013 | 0.0021 (worse) |
| Hunger error accumulated over 3 steps | 0.0100 | n/a | 0.0080 | 0.0019 |
| Sleep error accumulated over 3 steps | 0.0073 | n/a | 0.0042 | 0.0012 |
| Does the object stay? AUC; EAT on food | n/a | 0.669; 0.508 | 0.958; 0.994 | 0.962; 0.994 |
| Afforded sets agree after 3 steps | 0.805 | n/a | 0.905 | 0.908 |
| Distance of other objects | 1.79 | n/a | 1.82 | 1.79 |

**Did it learn the clock?** Among 150 000 sampled non-eating cycles of validation, 7 488 are hunger steps. A forecast above 0.015 catches **91%** of them in v4 (**0%** in v3), with 9% false alarms. The mean forecast on a step cycle is +0.0235 (the step is +0.0297) and on other cycles +0.0002. The contact forecasts for eating are unchanged (green -0.159 vs -0.158; cactus pain +0.413 vs +0.483).

Reading: the window removes the hunger and sleep errors (hunger is now better than "nothing changes" on routine cycles, 0.0007 against 0.0015), and the multi-step accumulation improves a lot. Tedium got slightly worse. One training run, one seed; the test trial has not been opened for v4.

## Analysis
- **What works:** which objects stay, which actions they afford next, and what an act does to the drives, including its after-effects and the type-by-type ranking at contact. This is the structure a planner needs.
- **What does not:** where the other objects move when the creature moves. Under WANDER the creature turns by a random angle of up to 30 degrees (read in `FullAppraisal`), so no model can predict it. Hunger on cycles without eating: the model scores 0.0026 against 0.0015 for "nothing changes", **but this is not imprecision.** Hunger does not drift by a small constant each cycle. In the data it stays unchanged on 95% of non-eating cycles and rises by a fixed step of +0.0297 on the rest, every 20 cycles (78% of the gaps are exactly 20, 97% within one cycle). The average is +0.0015 per cycle. The model forecasts that average, which is the best forecast in squared error when you do not know when the step comes; "nothing changes" scores better in mean absolute error only because the middle value is 0. The step is predictable if the model can see where it is in the 20-cycle count; v3 sees only the previous cycle. v4, which reads the last 24 cycles, catches 91% of the steps. An earlier version of this report and of the design note described the +0.0015 as a constant per-cycle drift and attributed the gap to loss scaling; both were wrong. The same lumpiness holds for the other drives (sleep: a change of -0.03 on 11% of cycles; tedium: a per-act constant; pain: runs of decay).
- **Limits:** "nothing changes" is a strong baseline for geometry because one step moves distances by only 2 to 3 units; rollouts cover only the rows whose target stays in the predicted scene; the sampling is random, not stratified by hunger; v2 and v3 were chosen after looking at validation (trial 8 was then opened once, see "Test"); the history is one step and longer inertia was not tested; the cactus pain is estimated within noise (under in validation, over in test).
