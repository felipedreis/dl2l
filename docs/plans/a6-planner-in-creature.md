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
