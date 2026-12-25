# A6 planner branch: what was done and what comes next

Branch `feature/a6-planner`, epic #139, December 2026. Merged to `main` through PR #142. This note is the index; details are in the files it names. Everything here is exploratory unless a report says otherwise, and nothing is a confirmed test result (trial 8 of the scene data is still closed for every model after v3).

## Done

**Design (decided 2026-12-04/05).** The world model takes the whole scene and the drives and predicts the next scene and the next drives. The value is the fixed V(K|H). The affordance rules run unchanged on the predicted scene. This replaced the per-object critic. See `docs/plans/jepa-worldmodel-design.md`. Neuromodulation was retired (#140; code not yet removed).

**Data.** Transition logging, `arbiterEpsilon`, approach commitment, CCAD collections `a6_collect`, `a6_collect2`, `a6_approach`.

**Perception bug (#141), fixed.** The detector reported only part of what was in the vision cone and smell disk. **Every experiment before commit `a617887` used the faulty perception**, including the arbiter ladder, the Kalman work and scene models v3/v4. See `docs/research-diary.md`.

**Scene models** (`ml/scene/`).

| Model | What it is | Main reading | Report |
|---|---|---|---|
| v1-v3 | one step of history | predicts which objects stay and the effect of acts; not where objects move under WANDER | `a6_scene_offline_report.md` |
| v4 | 24-cycle window | finds the hunger rhythm, which needs a window longer than its period | `a6_window_length_report.md`, `a6_scene_comparison_report.md` |
| v5 / v6 | v3 / v4 retrained on corrected perception, one slot per object with sense flags | stay-or-not AUC 0.963 / 0.966; v6 better on most drives | `a6_scene_v5_report.md` |

Long APPROACH rollouts (`a6_long_rollout_v5_report.md`): v5/v6 beat a constant-step guess on target distance for about 3 steps, tie near 5 and are worse from 8; contact is predicted within 3 steps of the real one in 64% / 70% of runs.

**Planner in the creature** (`creature.planner`, `docs/plans/a6-planner-in-creature.md`): beam search (depth 10, beam 2, discount 0.95, all untuned), keeps and follows its plan while predictions hold, v3-v6 selectable by `plannerModel`.

**Code quality and runtime.** Project-wide naming rules in Checkstyle; DJL 0.31.0; `maxDecisionCycles`.

**Planning cost (2026-12-23).** v6 now encodes its history once per scene: 75 -> 41 ms per plan on the Mac, same decisions; v5 unchanged (about 40 ms Mac, 90-100 ms in the aarch64 container). Not yet measured on CCAD.

**Single-creature experiment** (`a6_planner_single`, 20 seeds per arm, recipe in `docs/experiments/`). **Run, no report yet.** Corrected on 2026-12-25: the first version of this table counted processed decisions as cycles lived, and said that the planners ate more, were less hungry and lived far shorter. All three were wrong. The planner is slower than the tick, so decisions wait in a queue and part of them are never processed before death.

| Mean over creatures unless stated | arbiter | planner v5 | planner v6 |
|---|---|---|---|
| median cognitive cycles lived | 4961 | 4581 | 4461 |
| share of cycles whose decision was processed | 1.00 | 0.69 | 0.47 |
| food eaten (EAT that lowered hunger) per 1000 cycles | 0.55 | 0.22 | 0.29 |
| share of life time at hunger >= 4 | 0.41 | 0.45 | 0.45 |
| SLEEP share of processed decisions | 0.17 | 0.68 | 0.30 |

Paired by seed against the arbiter, 95% intervals: cycles lived v5 -518 (-903 to -188), v6 -379 (-875 to +136); food per 1000 cycles v5 -0.33 (-0.52 to -0.15), v6 -0.26 (-0.56 to +0.06).

A first look at the deaths (2026-12-25): the code ends a life only when hunger or sleep reaches 7, and it was hunger. The planner creatures' decisions lag behind the world by tens of seconds at death (a subagent's measurement, not rechecked). That the lag causes the food shortfall is an interpretation; no run without lag tests it. v5's frequent SLEEP is a separate question. The planner settings and value are untuned and the planner does not learn, so this is not evidence against planning.

## Next, on new branches from `main`

1. **Decide what to do with the decision queue** (drop old stimuli, or make the simulation wait for the planner), then run the comparison again and report it. Also find out why v5 sleeps when sleep is not needed.
2. **Test the value and the model at the decision:** offline depth-1 test (EAT against AVOID at contact) and an outcome test of the value.
3. **Planning time.** Measured on 96 logged scenes, one plan each, not implemented:
   - SLEEP and WANDER once per scene: rows -57%, same decision in 92/96 (v5) and 90/96 (v6). Changes the search.
   - Beam 2 to depth 5, then 1: rows -23%, same decision 93/96 and 96/96. Plain `plannerBeam` 1 saves more (-46%, 94/96 and 92/96).
   - Benchmark on CCAD, and decide what happens when a plan takes longer than the 33 ms tick.
   - These change decisions: settle them before the next experiment.
4. **With the researcher:** the rule to choose between v5 and v6; planner settings; arbiter integration (#136) and its confidence measure (deferred).
5. **Housekeeping:** remove the neuromodulation code (#140); close #141; rewrite the sub-issues #133-#138, which still describe the earlier critic design.

## Known limits to keep in mind
- Perception lags two cycles (left as is).
- The models learned from the arbiter's choices, so acts it rarely took are unverified.
- An unmerged branch (`worktree-agent-a534e9d24773148fd`, 2026-12-18) holds an earlier version of the v6 speed-up plus frozen modules. Timed back to back with the merged one, they were equal within noise.
