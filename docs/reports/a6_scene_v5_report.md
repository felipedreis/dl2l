# Report: the scene model retrained on the corrected world (v5, v6), one slot per object with a flag per sense

Epic #139 · Pre-registration: [`docs/experiments/a6_scene_v5_recipe.md`](../experiments/a6_scene_v5_recipe.md) (written before any code, followed as written; the interpretations it left open are listed under Assumptions) · Protocol: [`docs/experiments/a6_scene_comparison_recipe.md`](../experiments/a6_scene_comparison_recipe.md), section 4 · Data: `a6_collect2` ([report](a6_collect2_report.md)) · Code: `ml/scene/data_objects.py`, `model_objects.py`, `prepare_objects.py`, `train_objects.py`; `analysis/diagnostics/a6_scene_v5_compare.py`, `a6_scene_v5_gbm.py`, `a6_scene_v5_figure.py` · Results: `docs/reports/figures/a6_scene_v5/` (`results.json`, `results_per_creature.json`) · Written 2026-12-17.

Trial 8 (seed 20507, the offline test) was not read, prepared or evaluated.

## Purpose
Train the scene model in the world after the vision fix (#141), on a representation that keeps what the creature's list says: one slot per object, with flags for which senses report it. Measure how well it predicts the next scene and the drives on the validation creatures, and how the old models v3 and v4 (trained on the faulty perception, first entry kept, no sense information) do on the same validation data.

## Assumptions
- **Data.** Train: trials 1-6 (seeds 20500-20505), 1,138,610 transitions, all used. Validation: trial 7 (seed 20506), 139,965 transitions, **15 validation creatures** (5 per density, one life each). A transition needs the creature's decision at the next cycle. Creatures in a6_collect2 live 3-5 times shorter than in a6_collect, and the train set is smaller than v3's (1.1 million against 1.2 million sampled of 4.0 million).
- **Representation (recipe, section 2).** Entries of an object merged into one slot; flags sees/smells/touches; contact if any entry says contact; target first, then first-appearance order, at most 12 slots. The target is the object of the entry at `target_rank` (`target_key` is not read; a test checks this).
- **Interpretations the recipe left open** (my choices, stated here so they can be overruled):
  1. When an object has more than one sight or smell entry with different geometry (0.2% of sight-smell pairs), the geometry is the **first such entry in arrival order**.
  2. The split "target seen / only smelled / touched" uses the words literally and the **groups overlap**: *seen* = seen (whatever else), *only smelled* = smelled and neither seen nor touched, *touched* = touched (whatever else). Transitions whose target is the creature itself are in none. Validation sizes: seen 65,820, only smelled 71,000, touched 9,942 transitions.
  3. In 3-step rollouts the model does not predict the sense flags, so v5/v6 keep the **flags of the first cycle** for the following steps (a slot the model drops is zeroed, flags included).
  4. v3/v4 read scenes from the old builder; **every row is scored against the new builder's labels**. Both builders give the same transitions, objects and slot order on this validation data (checked in the script: keys, masks, types, targets, drives identical); the labels differ only where an object's first entry next cycle is a touch.
  5. `auc_EAT_food` ("does the object stay" for the target of an EAT on food) uses red and green apples as food, as in `a6_scene_offline.py`; it is per creature and missing where a creature's EATs on food all end the same way.
  6. The `gbm` reference gets the earlier gbm row's per-object features plus the three flags, and is fitted on 400,000 sampled train transitions (as the earlier gbm row; the trees on every slot of 1.1 million rows were not attempted). It has no rollouts.
  7. v4 has three seeds: `a6_scene_v4`, `a6_scene_v4_seed1` and `a6_cmp/v4_s2` (the third seed trained for the earlier comparison).
- **Training (recipe, section 4).** AdamW lr 1e-3 (weight decay 1e-4 as in `train.py`), batch 1024, one-cycle, 12 epochs, Huber on standardised targets, geometry standardised, last epoch saved (no selection on validation). Local, on `mps`: v5 226-289 s per seed, v6 521-615 s per seed.
- **Reading (protocol).** Each number is the mean over the 15 validation creatures (each weighted equally), averaged over the seeds, with the range of the per-seed means. Comparisons are paired by creature: 95% interval from 5,000 resamples of the creatures. The protocol calls a difference detectable only if the interval excludes 0 **and** the difference exceeds the wider seed range of the two rows. One validation seed (one world) only.

## Hypothesis
The recipe states none: it measures. No pass/fail rule, no threshold.

## Results
![Comparison](figures/a6_scene_v5/comparison.png)

All validation transitions, mean over the 15 validation creatures, seed range in brackets (copy, table and gbm have no seeds). Lower is better except where marked.

| | nothing changes | table | gradient boosting | v3 (old scenes) | v4 (old scenes) | v5 | v6 |
|---|---|---|---|---|---|---|---|
| Hunger steps caught (higher) | 0 | 0 | 0.0008 | 0 | 0.78 [0.72, 0.82] | 0 | 0.87 [0.86, 0.87] |
| Hunger error, non-eating cycles | 0.0015 | 0.0029 | 0.0028 | 0.0028 [0.0024, 0.0032] | 0.0014 [0.0013, 0.0016] | 0.0024 [0.0024, 0.0025] | 0.0008 [0.0008, 0.0008] |
| Sleep drive after a SLEEP | 0.0092 | 0.0096 | 0.0023 | 0.0049 [0.0045, 0.0056] | 0.0019 [0.0017, 0.0022] | 0.0020 [0.0020, 0.0021] | 0.0013 [0.0012, 0.0013] |
| Tedium on WANDER | 0.0498 | 0.0007 | 0.0004 | 0.0027 [0.0022, 0.0032] | 0.0035 [0.0029, 0.0041] | 0.0010 [0.0009, 0.0011] | 0.0009 [0.0008, 0.0010] |
| Pain, squared error | 0.0030 | 0.0032 | 0.0022 | 0.0024 [0.0024, 0.0025] | 0.0023 [0.0022, 0.0024] | 0.0021 [0.0021, 0.0022] | 0.0016 [0.0015, 0.0016] |
| Hunger error over 3 steps | 0.0063 | n/a | n/a | 0.0116 [0.0098, 0.0128] | 0.0079 [0.0064, 0.0088] | 0.0077 [0.0074, 0.0078] | 0.0029 [0.0025, 0.0034] |
| Does the object stay, AUC (higher) | n/a | 0.720 | 0.960 | 0.831 [0.814, 0.843] | 0.793 [0.741, 0.828] | 0.963 [0.963, 0.963] | 0.966 [0.966, 0.966] |
| Same, target of an EAT on food (higher) | n/a | 0.489 | 0.986 | 0.994 [0.992, 0.995] | 0.993 [0.993, 0.994] | 0.993 [0.989, 0.996] | 0.990 [0.986, 0.994] |
| Target distance, APPROACH | 4.27 | n/a | 0.42 | 2.26 [2.09, 2.37] | 2.47 [2.25, 2.80] | 1.32 [1.29, 1.38] | 1.20 [1.16, 1.21] |
| Target distance, AVOID | 2.81 | n/a | 0.76 | 3.09 [2.97, 3.28] | 3.33 [2.76, 3.80] | 1.03 [1.02, 1.05] | 0.96 [0.94, 0.98] |
| Target distance, ESCAPE | 3.82 | n/a | 1.30 | 7.63 [7.31, 7.96] | 7.26 [6.93, 7.47] | 1.28 [1.24, 1.32] | 1.09 [1.01, 1.17] |
| Distance of the other objects | 1.96 | n/a | 1.64 | 2.98 [2.91, 3.13] | 2.98 [2.93, 3.04] | 1.65 [1.64, 1.66] | 1.62 [1.61, 1.64] |
| Afforded sets agree after 3 steps (higher) | 0.661 | n/a | n/a | 0.389 [0.370, 0.399] | 0.343 [0.322, 0.367] | 0.856 [0.856, 0.857] | 0.861 [0.861, 0.861] |

Squared errors of hunger, sleep and tedium are in `results.json` (v5: 5.7e-5, 4.7e-5, 2.7e-5; v6: 2.2e-5, 2.3e-5, 9.7e-6).

**Paired differences, 15 validation creatures** (difference, 95% interval; *detectable* in the protocol's sense unless marked "not"; a selection, every contrast and metric is in `results.json`):

| Contrast | Numbers |
|---|---|
| v6 - v5 | hunger steps caught +0.87 [0.85, 0.88]; routine hunger -0.0017 [-0.0017, -0.0016]; sleep after SLEEP -0.0008 [-0.0009, -0.0006]; hunger over 3 steps -0.0048 [-0.0049, -0.0047]; AUC +0.003 [0.002, 0.004]; target distance APPROACH -0.13 [-0.18, -0.08], AVOID -0.07 [-0.10, -0.05], ESCAPE -0.20 [-0.24, -0.15]; afforded sets +0.005 [0.003, 0.006]. Not detectable: tedium on WANDER -0.0001 [-0.00014, -0.00007] (within the seed range), other objects' distance -0.03 [-0.04, -0.02] (within the seed range), EAT-on-food AUC -0.003 [-0.009, 0.001] |
| v3 - v5 | AUC -0.13 [-0.15, -0.12]; afforded sets -0.47 [-0.52, -0.42]; target distance APPROACH +0.94 [0.79, 1.12], ESCAPE +6.3 [6.1, 6.6]; other objects +1.34 [1.14, 1.57]; tedium on WANDER +0.0017 [0.0014, 0.0019]; sleep after SLEEP +0.0028 [0.0026, 0.0031]; hunger over 3 steps +0.0040 [0.0037, 0.0042]. Not detectable: routine hunger +0.0003 [0.0003, 0.0004] (within v3's seed range), EAT-on-food AUC |
| v4 - v6 | AUC -0.17 [-0.18, -0.16]; afforded sets -0.52 [-0.57, -0.47]; target distance APPROACH +1.27 [1.13, 1.43], ESCAPE +6.2 [5.9, 6.5]; tedium on WANDER +0.0026 [0.0023, 0.0029]; routine hunger +0.0006 [0.0006, 0.0007]; hunger over 3 steps +0.0050 [0.0045, 0.0055]. Not detectable: hunger steps caught -0.09 [-0.11, -0.07] (within v4's seed range) |
| gbm - v5 | target distance APPROACH -0.90 [-1.09, -0.75], AVOID -0.27 [-0.33, -0.20]; AUC -0.003 [-0.004, -0.002]; tedium on WANDER -0.0006 [-0.0007, -0.0006]; routine hunger +0.0003 [0.0003, 0.0003]. Not detectable: ESCAPE distance, other objects' distance |
| gbm - v6 | target distance APPROACH -0.78 [-0.91, -0.66], AVOID -0.20 [-0.25, -0.13]; AUC -0.006 [-0.008, -0.005]; tedium on WANDER -0.0005 [-0.0006, -0.0005]; sleep after SLEEP +0.0010 [0.0009, 0.0012]; routine hunger +0.0020 [0.0020, 0.0020] |
| copy - v5 / copy - v6 | afforded sets -0.20 [-0.21, -0.18] / -0.20 [-0.22, -0.18]; routine hunger -0.0009 [-0.0009, -0.0009] (copy better than v5) / +0.0007 [0.0007, 0.0008] (v6 better); hunger over 3 steps -0.0014 [-0.0016, -0.0011] (copy better than v5) / +0.0034 [0.0032, 0.0037] (v6 better) |

**By the target's senses** (overlapping groups; mean over the 15 validation creatures, 14 for "touched" on APPROACH):

![By target sense](figures/a6_scene_v5/by_target_sense.png)

| | seen | only smelled | touched |
|---|---|---|---|
| Target distance APPROACH: v3 / v4 / v5 / v6 | 2.38 / 2.62 / 1.23 / 1.08 | 2.19 / 2.37 / 1.40 / 1.28 | 14.9 / 15.0 / 2.03 / 1.61 |
| Same, nothing changes / gradient boosting | 4.48 / 0.39 | 4.15 / 0.44 | 4.97 / 3.53 |
| AUC: v3 / v4 / v5 / v6 | 0.824 / 0.791 / 0.951 / 0.955 | 0.832 / 0.790 / 0.974 / 0.976 | 0.876 / 0.851 / 0.965 / 0.969 |
| Afforded sets after 3 steps: copy / v3 / v4 / v5 / v6 | 0.585 / 0.377 / 0.323 / 0.826 / 0.832 | 0.721 / 0.385 / 0.351 / 0.881 / 0.884 | 0.715 / 0.514 / 0.318 / 0.881 / 0.884 |
| Hunger over 3 steps: copy / v5 / v6 | 0.0067 / 0.0077 / 0.0031 | 0.0060 / 0.0076 / 0.0027 | 0.0065 / 0.0075 / 0.0030 |

v6 - v5 on the target distance of APPROACH: seen -0.15 [-0.21, -0.09], only smelled -0.12 [-0.16, -0.08] (both detectable), touched -0.42 [-0.68, -0.17] (interval excludes 0 but within the seed range: not detectable; 14 creatures). Seed ranges of every cell are in `results.json`.

## Analysis
- **v3 and v4 on the corrected world.** On the scene they are far behind the models trained on it: stay-or-not AUC 0.83 and 0.79 against 0.96-0.97, afforded sets after 3 steps 0.39 and 0.34 against 0.86 (below "nothing changes", 0.66), target distance after ESCAPE 7.3-7.6 against 1.1-1.3, and around 15 when the target is touched (an object whose first entry is a touch enters them at distance 0). On the drives the gap is smaller: v4 catches 78% of the hunger steps (90% in the earlier comparison on the old validation data) and its sleep error after a SLEEP (0.0019) is level with v5's (0.0020). These numbers describe models evaluated in a world they were not trained in and on scenes built in a way they never saw; they say nothing about how a v3/v4 retrained on this data would do.
- **v5 and v6.** On the scene the two are close: AUC 0.963 and 0.966, afforded sets 0.856 and 0.861, other objects' distance 1.65 and 1.62; v6 is detectably better on the target distances by 0.07-0.20 and on AUC by 0.003. On the drives v6 is detectably better on every measurement except tedium on WANDER (its tedium squared error is detectably lower): it catches 87% of the hunger steps (v5: 0), halves the routine hunger error (0.0008 against 0.0024) and the 3-step hunger error (0.0029 against 0.0077). v5 is worse than "nothing changes" on routine hunger and on 3-step hunger, as v3 was in the earlier comparison; v6 is better than it on both.
- **The gradient-boosted reference** is detectably better than both on the target distance (APPROACH 0.42 against 1.32 and 1.20) and on tedium, close to them on AUC (0.960, slightly below both) and worse than v6 on hunger and sleep. Its target-distance advantage does not hold when the target is touched (3.53 against 2.03 and 1.61). Why the trees are so much better on the target's distance is not examined here.
- **By sense.** v5 and v6 are similar across the three groups (AUC 0.95-0.98, afforded sets 0.83-0.88); errors on the target's distance are largest when it is touched (1.6-2.0). The groups overlap and the touched group is small (9,942 transitions), so these are descriptions, not comparisons between groups.
- **Limits.** 15 validation creatures from one validation seed; creatures in this collection live 3-5 times shorter than in the old one and the train set is smaller; v3/v4 were not trained in this world; the rollout keeps the first cycle's sense flags; the gbm row uses 400,000 train transitions and has no rollouts; interpretations 1-7 under Assumptions were mine. Trial 8 stays closed: nothing here is a test result. Choosing between v5 and v6 is left to the researcher (recipe, section 6).
