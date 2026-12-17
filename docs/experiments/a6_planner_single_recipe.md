# Recipe (DRAFT, not approved): the planner against the arbiter, one creature per trial

Epic #139 · Draft written 2026-12-17 while the researcher slept. **Nothing here has been run, and nothing may be run until the researcher has answered the open points of section 8.** The numbers in it are proposals, marked as such. Follows the review of what we skipped (`docs/plans/a6-planner-in-creature.md`), the vision fix (#141) and the retrained models (`docs/reports/a6_scene_v5_report.md`).

## 1. Question
In the corrected world, with each creature alone in its world, does a creature whose action is chosen by the scene-model planner survive and feed differently from the classic arbiter creature? One creature per trial removes competition for food and the shared CPU between creatures, so the difference is the policy's.

## 2. Arms (paired by seed and world)
| Arm | What |
|---|---|
| `arbiter` | the classic `a3_kal` creature, **exploration 0.03 (the paper default)**, not the 0.15 of the collection runs |
| `planner_v5` | the planner (model v5, one step of history) |
| `planner_v6` | the planner (model v6, 24-cycle window) |
Planner settings, **fixed and untuned** (chosen by me, not derived): depth 10 (asked for by the researcher), beam 2, discount 0.95, plan kept while the correlation of predicted and observed changes stays above 0 (squared error below 1 when the correlation is undefined). The planner never learns and does not explore; the arbiter learns during its life. Both facts are part of the comparison and are stated in the report.
Both planner arms run because the rule to choose between v5 and v6 is not written yet.

## 3. Design (proposals)
- One creature per trial. **Seeds 20600-20619 (20 per arm, the same in every arm)**, disjoint from every earlier run.
- World: the plants world of `a6_collect`, density `mid` (50 red + 50 green + 150 gray apples, 140 cactus, 140 aloe) **scaled to one fifth for one creature (10 + 10 + 30 apples, 28 cactus, 28 aloe)** so the food per creature is that of the five-creature world. (Open point 2.)
- A creature's life ends by death or at a **cycle cap of 30,000 decisions** (proposal; the arbiter creatures of the corrected collection lived 7,500 to 19,000 cycles on average, up to 62,000), so every arm gets the same number of cycles and a slower planner does not get fewer. This needs a new setting `maxDecisionCycles` (no effect by default) in the simulator. (Open point 3.)
- Transition log on (sense, target rank, perception queries) so the behaviour can be analysed.

## 4. What is read (descriptive; per creature, paired by seed)
Cycles lived until death (censored at the cap, with the share censored), eats per 1,000 cycles and which objects were eaten (cactus share), share of decisions at hunger >= 4, plan time per cycle, share of cycles that used a kept plan and the replan reasons, act mix. Each difference between arms is the paired difference over the 20 seeds with a 95% interval (5,000 resamples); nothing is a pass/fail rule and no threshold is set.

## 5. Needs before it can run
1. The Java encoding of v5 and v6 with its parity tests (in progress, own branch) merged.
2. The cycle-cap setting (small Java change, off by default) and a test.
3. The conf and spec files and a fresh preview image pinned by its `sha-` tag; CCAD quota checked.
Cost: 3 arms x 20 trials; a planner trial is slower than an arbiter trial (a plan of about 0.1 s to 1 s every few cycles), one creature per job.

## 6. Known limits, stated before the run
- The planner settings and the value (`V(K|H)` with equal drive weights) are not tuned; a failure to beat the arbiter is not evidence against planning.
- The models were trained on the arbiter's actions (including exploration), so predictions for acts the arbiter rarely took are unverified.
- Depth 10 sees an APPROACH reach contact only for food within about 35-40 units.
- One world design, one density, one planner setting.

## 7. Not decided here
v5 against v6, planner settings, the value function, any use of the result beyond looking at it; the arbiter's weaker or stronger exploration.

## 8. Open points for the researcher (answers needed before anything runs)
1. Arms: arbiter at exploration 0.03 plus both planner models, or fewer?
2. Food: scale the world to one fifth (same density per creature) or keep five times more food per creature?
3. Cycle cap: 30,000 decisions, or another number (or no cap and a time cap only)?
4. Seeds: 20 per arm, or more?
5. Density: only `mid`, or all three densities as in the collection?
