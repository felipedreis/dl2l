# Report: can a structured scene model predict the next scene and the drives? (offline, validation trial 7)

Epic #139 · Design: [`jepa-worldmodel-design.md`](../plans/jepa-worldmodel-design.md) §5 · Data: `a6_collect` (HF `a6_collect/`) · Code: `ml/scene/`, `analysis/diagnostics/a6_scene_offline.py`, `a6_scene_figures.py`
Offline only: no Java, no simulator run. Trial 8 (the offline test) was **not opened**.

**In short.** The model learns what stays in the scene, which actions are afforded after a step, and what an act does to the drives (eating, tedium), clearly better than both baselines.
It does **not** learn how the other objects move when the creature moves: for them it is no better than "nothing changes". By the rule fixed before the run, **the check fails on geometry (G) and passes on presence (P) and on the drives (H).**

## Purpose
Before building any planner: does a model of the whole scene plus the drives predict one cycle ahead, and a few cycles ahead, better than the obvious baselines?

## Assumptions
- Scene = the creature's candidate set per cycle (`decision_percepts`), not the whole field of view; at most 12 slots, the target first (p99 of the scene size is 12). Features per object: type, distance, bearing, contact (the creature's own motion is **not** an input).
- Train = trials 1-6 of all three food densities (4.03 M transitions; 1.2 M sampled for training), validation = trial 7 (567 k transitions). Split by whole seed. Model: per-slot MLP with the mean of the other slots as context, 39.7 k parameters, 12 epochs (about 4 minutes on the Mac).
- Baselines: **copy-last-state** (nothing changes, every slot stays) and **train-fitted tables** (presence and contact by action, target, type, contact; change of drives by action, target type, target contact).
- The actions of a rollout are the ones the creature actually took; an object predicted gone stays gone; new objects are never added.
- Two runs. **v1** had a geometry loss about 40 times smaller than the presence loss; **v2** standardises the geometry targets. v2 was made after v1 failed on validation. The pass rule did not change; v2 is the run reported.

## Hypothesis (fixed in the script before the numbers were read)
- **G** distance error of the model <= 0.8 x copy on the target slot of APPROACH / AVOID / ESCAPE rows (true distance < 150) **and** not worse than copy on the other slots.
- **P** presence AUC >= the table's + 0.01, and >= the table's on EAT-on-food targets.
- **H** squared error of the change of each drive <= 1.02 x the table's.

## Results
![Geometry by action](figures/a6_scene_offline/geometry.png)

- **G fails.** Target slot under APPROACH / AVOID / ESCAPE: 2.46 vs 3.12 (0.79 x copy, passes the 0.8 bar). Other slots: 1.91 vs 1.79 (worse than copy), so the rule fails. Per action, distance improves only for APPROACH (2.4 vs 3.3) and AVOID (2.3 vs 2.8); for WANDER, OBSERVE, SLEEP and EAT the model is level with or worse than copy. Bearings are within about 1 degree of copy everywhere, better only for AVOID.

![Presence, drives, affordances](figures/a6_scene_offline/presence_drives_affordances.png)

- **P passes.** AUC 0.941 against 0.669 for the table over 1.27 M slots; for the target of an EAT on food (a 54% chance that the apple stays), 0.718 against 0.508.
- **H passes in all four drives**: hunger 2.4e-4 vs 3.3e-4, sleep 7.3e-5 vs 8.6e-5, pain 1.56e-3 vs 1.89e-3, tedium 8e-6 vs 1.04e-4. The largest gains: EAT hunger error 0.030 vs 0.061 and WANDER tedium 0.0012 vs 0.0137. Where it is worse: OBSERVE tedium 0.0006 vs 0.0003 (both tiny).
- **Contact** is easy and uninformative: AUC 0.998, but accuracy 98.6% against 98.5% for copy, because contact rarely changes.

![Rollouts](figures/a6_scene_offline/rollouts.png)

- **Rollouts of 1-3 steps** (100 000 sampled starts; 72% and 58% still have the next target in the predicted scene at steps 2 and 3): the afforded (object, action) sets agree with the actual scene at Jaccard 0.89 / 0.90 / 0.88, against 0.82 / 0.82 / 0.80 for copy; the model is right about which objects remain 90% of the time against 79 to 74%. Distance error grows more slowly than copy's (3.53 vs 4.38 at step 3). The availability of EAT improves only slightly (0.947 vs 0.939 at step 1, 0.904 vs 0.882 at step 3). Cumulative hunger after one step is **no better than copy** (MAE 0.0032 vs 0.0028): hunger moves only at EAT.

## Analysis
- **What works:** the structure the planner needs: which objects stay, which actions they afford next, and what an act does to the drives, especially tedium and EAT. That is the part a per-object critic could not express.
- **What does not:** the motion of the *other* objects when the creature moves. A likely cause (not tested): the scene does not say how fast or in which direction the creature moves, and its step depends on arousal and heading. Under WANDER the direction is random, so "nothing changes" is hard to beat. The check to run: add the creature's speed and heading (probably in `body_states`) to the input and see if the geometry of non-target slots becomes predictable.
- **Limits:** copy is a strong baseline because one step changes distances by only 2 to 3 units; the AUC for contact says little; the rollout covers only rows whose target stays in the predicted scene; the sampling for training and rollouts is random, not stratified by hunger.
- **For the design:** the planner can use presence, affordances and the drive model today. It should not trust predicted bearings of non-target objects until the motion input exists. The far-object question (approach until contact) depends on the target's distance, which does improve under APPROACH (-27% error) but is untested over 10 or more steps.
