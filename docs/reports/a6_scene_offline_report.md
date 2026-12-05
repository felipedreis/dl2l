# Report: can a structured scene model predict the next scene and the drives? (offline, validation trial 7)

Epic #139 · Design: [`jepa-worldmodel-design.md`](../plans/jepa-worldmodel-design.md) §5 · Data: `a6_collect` (HF `a6_collect/`) · Code: `ml/scene/`, `analysis/diagnostics/a6_scene_offline.py`, `a6_scene_figures.py`
Offline only: no Java, no simulator run. Trial 8 (the offline test) was **not opened**.

**In short.** A model of the whole scene plus the drives predicts the next cycle clearly better than both baselines on which objects stay, on which actions they afford, and on what an act does to the drives, **once it also knows the creature's previous act and the last change of its drives** (the drives have inertia). By the rule fixed before the run, **G (geometry) still fails narrowly; P (presence) and H (drives) pass.**

## Purpose
Before building any planner: does a model of the scene and the drives predict one cycle ahead, and a few cycles ahead, better than the obvious baselines?

## Assumptions
- Scene = the creature's candidate set per cycle (`decision_percepts`), not the whole field of view; at most 12 slots, the target first. Features per object: type, distance, bearing, contact. The creature's absolute position is not an input (it does not know it).
- Train = trials 1-6 of all three food densities (4.03 M transitions; 1.2 M sampled), validation = trial 7 (567 k). Split by whole seed. Per-slot MLP with the mean of the other slots as context, 12 epochs (about 4 minutes on the Mac).
- Baselines: **copy-last-state** (nothing changes, every slot stays) and **train-fitted tables** (presence and contact by action, target, type, contact; change of drives by action, target type, target contact).
- Rollouts use the actions the creature actually took; an object predicted gone stays gone; new objects are never added.
- Three runs, in the order they were made after seeing validation results. **v1**: geometry loss about 40 times smaller than presence. **v2**: geometry targets standardised. **v3 (reported)**: v2 plus the *recent past* as input. Checked on the way: the effect of an act reaches the drives over the following cycles (after SLEEP the sleep drive moves -0.0041 in the next cycle; after EAT hunger rebounds +0.016 and pain falls -0.010; after ESCAPE pain falls -0.015), so (h_t, a_t) do not determine h_{t+1}. The inertia belongs in the model, not in rewritten labels.

![Architecture of the scene model](../figures/a6_scene_model/architecture.png)

## Hypothesis (fixed in the script before the numbers were read; unchanged by v2 and v3)
- **G** distance error <= 0.8 x copy on the target slot of APPROACH / AVOID / ESCAPE rows (true distance < 150) **and** not worse than copy on the other slots.
- **P** presence AUC >= the table's + 0.01, and >= the table's on EAT-on-food targets.
- **H** squared error of the change of each drive <= 1.02 x the table's.

## Results
![Geometry by action](figures/a6_scene_offline/geometry.png)

- **G fails, narrowly.** Target slot of APPROACH / AVOID / ESCAPE: 2.38 vs 3.12 (0.76 x copy, passes the bar). Other slots: 1.82 vs 1.79 (worse than copy by 0.03), so the rule fails. Distance improves only for APPROACH (2.3 vs 3.3) and AVOID (2.2 vs 2.8); for WANDER the gain is small, for OBSERVE, SLEEP and EAT it is level or worse. The second clause is not reachable under WANDER: the creature turns by a random angle of up to 30 degrees (`FullAppraisal`), which no model can predict. The rule is not changed after the fact.

![Presence, the drives after an act, afforded actions](figures/a6_scene_offline/presence_drives_affordances.png)

- **P passes.** AUC 0.958 against 0.669 for the table over 1.27 M slots; for the target of an EAT on food 0.994 against 0.508 (v2 without history: 0.718). The jump with history is probably because eating takes several cycles: a previous EAT on the same apple tells that it is about to be consumed. Not tested.
- **H passes in all four drives**, squared error against the table: hunger 5.7e-5 vs 3.3e-4, sleep 3.9e-5 vs 8.6e-5, pain 1.42e-3 vs 1.89e-3, tedium 6e-6 vs 1.04e-4.
- **The inertia.** Mean absolute error right after an act (v2 without history -> v3, copy last state in brackets): after SLEEP, sleep drive 0.0052 -> 0.0019 (0.0065); after EAT, hunger 0.0251 -> 0.0034 (0.0026, so level with copy, not better); after EAT, pain 0.0137 -> 0.0137 (0.0149); after ESCAPE, pain 0.0606 -> 0.0529 (0.0704).
- **Contact** is easy and uninformative: accuracy 98.8% against 98.5% for copy, because contact rarely changes.

![Rollouts](figures/a6_scene_offline/rollouts.png)

- **Rollouts of 1-3 steps** (100 000 sampled starts; 73% and 57% still have the next target in the predicted scene at steps 2 and 3): afforded (object, action) sets agree with the actual scene at Jaccard 0.91 / 0.91 / 0.91, against 0.82 / 0.81 / 0.81 for copy (v2: 0.89 / 0.90 / 0.88). Right about which objects remain: 91% against 79 to 74%. EAT availability: 0.961 / 0.949 / 0.940 against 0.939 / 0.897 / 0.882. Distance error grows more slowly than copy's (3.41 vs 4.38 at step 3). Cumulative hunger error is level with copy at step 1 (0.0027 vs 0.0028) and better at steps 2 and 3 (0.0054 vs 0.0065; 0.0080 vs 0.0100); the sleep drive is better at every step (0.0018 / 0.0032 / 0.0042 vs 0.0028 / 0.0055 / 0.0073).

## Analysis
- **What works:** which objects stay, which actions they afford next, and what an act does to the drives including its after-effects. That is the structure a planner needs, and what a per-object critic could not express.
- **What does not:** the motion of the other objects when the creature moves is mostly WANDER's random turn; bearings are within about 1 degree of copy everywhere except AVOID. Hunger right after an EAT is no better than assuming it continues to drift.
- **Limits:** copy is a strong baseline because one step changes distances by only 2 to 3 units; the rollout covers only rows whose target stays in the predicted scene; the sampling for training and rollouts is random, not stratified by hunger; v2 and v3 were chosen after looking at validation (trial 8 stays untouched); the history is one step, and whether longer inertia matters was not tested.
- **For the design:** the model now needs the creature's last act and last drive change as part of its state. In a rollout they come from the previous simulated step, which the evaluation does. The pass rules themselves (thresholds, tables as baselines, Jaccard) were set by the author of the script and are still to be reviewed with the researcher.
