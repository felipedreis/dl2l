# Report: the fair comparison table for the scene model (validation trial 7, 15 creatures)

Epic #139 · Pre-registration: [`docs/experiments/a6_scene_comparison_recipe.md`](../experiments/a6_scene_comparison_recipe.md) (written and committed before any run, run as written) · Code: `analysis/diagnostics/a6_scene_compare.py`, `a6_scene_gbm_reference.py`, `a6_scene_compare_figure.py` · Data: `docs/reports/figures/a6_scene_compare/` (`results.json`, `results_per_creature.json`)
Trial 8 stays closed. Every row predicts the whole next scene (a fixed requirement); the gradient-boosted row does it per object, with no object seeing the others.

**In short.** The cycle phase is what the model was missing: **v3 + phase finds 99% of the hunger steps** (v3 and v2: 0%, v4: 90%), cuts the hunger and sleep errors to less than half of v3's, and beats v4 on the drives with a smaller model. By the decision rule written beforehand it is **not** automatically adopted: its tedium error on WANDER (0.0013 to 0.0015) is above v3's seed range (0.0012 to 0.0013). The gradient-boosted reference is as good as the neural model on most things and **four times better on tedium** (0.0003). One thing the earlier reports got wrong is visible here: on all rows (no filter on what the model kept) v3 is worse than "nothing changes" on 3-step hunger and on routine hunger. v4 buys its hunger and sleep gains at a cost in tedium; v3 + phase gets the same gains at a smaller cost.

> **Correction (2026-12-11, researcher's objection, accepted).** The `v3 + phase` row is given the period: its input is the cycle count modulo 20, and 20 is the period I measured in the data. Its 99% therefore measures how well a hand-given timer works; **the model learned nothing about time**. It is a prior, not a result about the model, and it is not a candidate to carry forward on the strength of this table. Only `v4` had to find the rhythm from the creature's own record, and even v4 carries a weaker prior: its 24-cycle window was chosen after the period was known (a window shorter than 20 could not find it). Read the "In short" paragraph and section 'Reading and limits' with that in mind: the decision rule about `v3 + phase` is withdrawn, not just unmet.

## How to read it
Each number is the mean over the 15 validation creatures (each weighted equally, so they differ from the pooled numbers of the earlier reports), averaged over three seeds where a row has them. `*` = a detectable difference from v3: the 95% interval from resampling creatures, paired, excludes 0 **and** the difference is larger than the seed range. There are only 15 creatures (5 per density), so intervals are wide. Rollouts use the same 100 000 sampled rows for every row, with no filter on whether the model kept the target.

![Comparison](figures/a6_scene_compare/comparison.png)

| | nothing changes | table | gradient boosting | v2 no history | v3 | v3, no other-objects context | **v3 + phase** | v4 |
|---|---|---|---|---|---|---|---|---|
| Hunger steps caught | 0 | 0 | 0 | 0 | 0 | 0 | **0.99*** | 0.90* |
| Hunger error, non-eating cycles | 0.0015* | 0.0028* | 0.0028* | 0.0026* | 0.0026 | 0.0026 | **0.0006*** | 0.0008* |
| Hunger error, squared | 4.1e-4* | 2.6e-4* | 5e-5* | 2.4e-4* | 5e-5 | 5e-5 | **2e-5*** | 2e-5* |
| Sleep drive after a SLEEP | 0.0064* | 0.0072* | 0.0025* | 0.0049* | 0.0019 | 0.0019* | **0.0008*** | 0.0008* |
| Tedium on WANDER | 0.0356* | 0.0160* | **0.0003*** | 0.0013 | 0.0012 | 0.0012 | 0.0014* | 0.0022* |
| Hunger error over 3 steps | 0.0075* | n/a | n/a | 0.0108 | 0.0099 | 0.0097 | **0.0045*** | 0.0050* |
| Does the object stay (AUC) | n/a | 0.623* | 0.952* | 0.925* | 0.949 | 0.947* | 0.949 | 0.952* |
| Distance of other objects | 2.44 | n/a | 2.42* | 2.53* | 2.46 | 2.57* | 2.46 | 2.43 |
| Distance of the target, APPROACH | 4.39* | n/a | 3.04 | 3.07* | 3.00 | 3.04 | 3.02 | 2.98* |
| Afforded sets agree after 3 steps | 0.650* | n/a | n/a | 0.806* | 0.854 | 0.845* | 0.853 | 0.861* |

With the history shuffled at evaluation, v3 gets detectably worse on every drive, on AUC, on distances and on the afforded sets (so the history is really used). The cycle rule "+0.0297 when cycle mod 20 = 19" alone gets 0.0005 routine hunger error and catches 86% of the steps.

## The expectations written beforehand
1. **v3 + phase** finds the hunger steps: yes. Keeps tedium within v3's range: **no** (0.0013 to 0.0015 against 0.0012 to 0.0013, about 18% above). Beats v4 on balance: on the drives yes (paired by creature, v3 + phase minus v4: tedium -0.0007 [-0.0008, -0.0007]; routine hunger -0.0002; hunger over 3 steps -0.0005; steps caught +9 points), but v4 is slightly better on the scene numbers (AUC 0.9522 against 0.9486; afforded sets 0.861 against 0.853; other objects' distance 2.43 against 2.46).
2. **No other-objects context** differs from v3 on few numbers: yes, four, all small and mostly about the scene (other objects' distance +0.11, AUC -0.001, afforded sets -0.01, sleep after a SLEEP -0.00005); nothing on the other drives or the target's distance. Objects do influence each other a little.
3. **v2 (no history)** is worse after a SLEEP and on stay-or-not: yes (0.0049 against 0.0019; AUC 0.925 against 0.949).
4. **Gradient boosting** is at least as good as v3 on distance and presence: yes (AUC 0.952 against 0.949, detectable; other objects' distance 2.42 against 2.46, slightly below "nothing changes" at 2.44; that last gap was not tested). It is also much better on tedium and worse after a SLEEP.
5. **v4's tedium** above v3's seed range: yes (0.0021 to 0.0022).

## Reading and limits
- **The decision rule** (recipe, section 7) is not met on its tedium condition, narrowly. I have not changed it; whether v3 + phase is carried forward is a decision for the researcher. Against v4 it is the better compromise on the drives and costs about 1% of the scene numbers.
- **Tedium** is a sharp boundary (the change is clamped at a floor of 0.18). The tree model learns it almost exactly (0.0003); the neural models do not (0.0012 to 0.0022). That is a limit of how finely the neural input resolves the drive level, not of the idea of a whole-scene model.
- **The per-creature view** shows how little 15 creatures can say: only differences larger than the seed range are called detectable; many scene metrics are not.
- **Not in this table:** the gradient-boosted row has no rollouts and the table has no rollout or geometry numbers; trial 8; the far-object and far-near tests were not repeated for these rows.
