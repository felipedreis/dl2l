# Plan: the scene-model planner inside the creature

Epic #139 · 2026-12-16 · Replaces the shadow-mode idea (`a6-scene-model-in-creature.md`, whose Java path this reuses): the researcher meant the model **choosing** the actions. Design note: `jepa-worldmodel-design.md` (search fixed, cost V(K|H) fixed, no learned critic).

## What
With the setting `plannerModel` ("v3" or "v4") the creature picks its action with a search over the scene model's own rollouts instead of with the arbiter. Everything after the pick is unchanged (sleep gate, memory, operant learning, logging), and the arbitration row reads executed source `OTHER_CANDIDATE` when the planner's act differs from the arbiter's, as for the sleep gate and the approach commitment.

## The search (`ScenePlanner`)
- The state is the whole scene (every slot's distance, bearing, contact, still-there), the four drives and the creature's own history; the model predicts all of it one cycle ahead, and the prediction is fed back (v3: previous act and last change of the drives; v4: the 24-cycle window).
- Level 1: every (act, target) the creature's own affordance rules allow on the real scene (`FullAppraisal.actionsForPerception`). Deeper levels: every act those same rules allow on the **predicted** scene (distance decides contact, as in the creature).
- A step is worth `V(K|H) = d(H) - d(H+K)` (`HomeostaticValue`) for the predicted change K of the drives, times `discount^(step-1)`. A first (act, target) is worth the best total at the last depth; the planner takes the highest (ties at random, seeded). Nothing is learned: no critic, no tail value beyond the depth.
- Beam: for each first (act, target) only the best `plannerBeam` continuations are kept at each depth. A scene with no object left to act on keeps its total.
- Settings (`LearningSettings` / simulation conf): `plannerModel` (empty = off), `plannerDepth` (default 10, asked for by the researcher), `plannerBeam` (default 2), `plannerDiscount` (default 0.95). **Beam width and discount are values I chose, not tuned or derived**; they are settings so they can be varied.

## Logged
`planner_values`: for every cycle each first (act, target rank), its value q, whether it was chosen, and the time the plan took.

## Known limits, stated before the first run
- Depth 10 at 3-4 units per step sees an APPROACH reach contact only for food within about 35-40 units; far food gets no credit (the design note's "value does not fit in the depth").
- The model was trained on what the old arbiter did; rollouts of 10 steps leave that distribution (offline long-rollout numbers: error grows beyond 8 steps; the target's leaving is underpredicted).
- A plan costs a batch of model calls per level; if it is slower than the cycle, the creature's decisions per minute drop (measured, R1 of the pilot).

## Tests
Functional (creature harness): a hungry creature with an apple in contact eats it with v3 and v4; one row per cycle is marked chosen; a repeat gives the same run. Settings validation.

## Speed (2026-12-16, measured; `ScenePlannerBenchTest`, a typical 5-object scene, depth 10, beam 2)
- Time goes to the model calls (95%); building inputs, applying outputs and the affordance rules are about 1 ms. A plan sends about 4,000 rows in 10 batched calls.
- First pilot, in the container: v3 284 ms per plan, v4 1.75 s. The same plan on the Mac took 36 ms and 207 ms.
- Cause: the libtorch inside DJL 0.26 (torch 2.1.1) is slow on Linux aarch64: the same models take 21 ms (v3) and 1.5 s (v4) per 400 rows there, against 5.6 ms and 30 ms with torch 2.5.1. **DJL moved to 0.31.0 (torch 2.5.1)**; the full suite still passes.
- libtorch's JIT graph optimizer re-optimises for every new batch size (a plan has a different one at each depth): switching it off (`-Dai.djl.pytorch.graph_optimizer=false`, set in `scripts/run-dl2l.sh`) took the container plan from 244 to 131 ms (v3) and from 1,022 to 365 ms (v4).
- In the simulation (5 creatures planning at once) plans still average about 250 ms (median about 170 ms); two libtorch threads per call did not help (206 ms), so the flag is not set. The remaining levers are the number of rows (beam 1 halves it; SLEEP and WANDER do not depend on the target and are expanded once per object) and, for v4, encoding the 24-cycle history once per scene instead of once per row.

## Keeping a plan (2026-12-16)
The search finds the best path of `depth` steps; only its first act used to be executed and the rest thrown away. Now the rest is **kept and executed one step per cycle** while the plan still holds, and a new plan is made when it stops holding. No setting: this is how the planner works.
- **Holds** means, at every step: the planned object is still in view, the planned act is still allowed on it (the creature's affordance rules on the real scene), and the changes the model predicted since planning (every object still in the scene: presence, distance, bearing, contact; and the four drives, each divided by the model's own one-step scale from `scales.json`) are **correlated** with the changes observed now (Pearson over the whole vector): replan when the correlation is at or below `plannerCorrelation` (default 0, the natural cutoff). When one of the two vectors has no variation the correlation is undefined, and then the plan stays while its mean squared error (each component in the model's own one-step units, so 1 is one typical one-step change) is below 1, or below that of predicting no change at all. The 1 came from the logged errors of the first smoke: every replan of the earlier "must beat nothing-changes" rule happened in a scene that did not change at all, with plan errors smaller (median 0.2) than those of the steps it kept (median 1.0). In the first smoke 72% of the correlation replans were this undefined case, which is why the fallback exists.
- If the creature's executed act is not the one the planner asked for (the sleep gate, the approach commitment), the kept plan is dropped.
- Logged in `planner_values`: a cycle that used a kept step has one row (the act, no value, `cached`); every plan cycle's `reason` says why it replanned (`fresh`, `target_gone`, `act_unavailable`, `overridden`, `mismatch` = correlation at or below the setting, `error_vs_still` = the fallback: undefined correlation and the squared error at least 1 and not below that of "nothing changes"), and `corr` holds the correlation checked.
- Known blind spot: correlation ignores size (right direction, twice the change, still correlates); it is a rule for "has the plan lost the scene", not for how accurate it is.

## First result with the corrected scene (2026-12-17, exploration; `a6_planner_local`, one trial per arm, seed 20300, 12 minutes)
After the duplicate-object fix (the Java scene now equals the training scene, `SceneShadowRealScenesTest`), planner v3 **sleeps 90.5% of its cycles with five creatures and 93.7% with one**, eats in 0.4% / 0.3% (arbiter in the same number of cycles: 1.9% / 1.7%), and spends 45% / 42% of its decisions at hunger >= 4 (arbiter 5% / 0%). The earlier pilots (runs 1-3) that looked favourable (more eating, preference for red and green apples) ran with duplicated slots in about 17% of cycles and are not evidence. Where EAT was an option in a fresh plan (191 of 3,359), its value was below SLEEP's when hunger was under 2 (-0.03 against 0.17) and above it when hunger was 4 or more (0.08 against 0.01, better in 38% of those plans). Fresh plans now take about 40 ms (fewer slots); v4 still 750-1,000 ms and gets about 780 cycles per creature. Open: whether this is the model's counterfactual predictions (it was trained on the arbiter's acts), the value (equal drive weights, no learning, no exploration), or both; the offline depth-1 test and the outcome test of the value are the next steps.
