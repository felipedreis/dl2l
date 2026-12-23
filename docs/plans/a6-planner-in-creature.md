# Plan: the scene-model planner inside the creature

Epic #139 · 2026-12-16 · Replaces the shadow-mode idea (`a6-scene-model-in-creature.md`, whose Java path this reuses): the researcher meant the model **choosing** the actions. Design note: `jepa-worldmodel-design.md` (search fixed, cost V(K|H) fixed, no learned critic).

## What
With the setting `plannerModel` ("v3", "v4", "v5" or "v6"; see "Models v5 and v6" below) the creature picks its action with a search over the scene model's own rollouts instead of with the arbiter. Everything after the pick is unchanged (sleep gate, memory, operant learning, logging), and the arbitration row reads executed source `OTHER_CANDIDATE` when the planner's act differs from the arbiter's, as for the sleep gate and the approach commitment.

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
Characterisation (`ScenePlannerCharacterisationTest`): a fixed 30-cycle scenario through `decide` with both models must give exactly the recorded output (`src/test/resources/planner/scene_planner_golden.txt`; skipped on a platform other than the one that recorded it, since the native libtorch differs). Unit tests without a model: `PlanValidityTest` (correlation, mismatch and error fallback, gone target, unavailable act), `PlanChoiceTest` (ties, beam, best rollout, kept path).

## Code (refactor of 2026-12-17, no change of behaviour)
The planner is part of action selection, so it lives in `br.cefetmg.lsi.l2l.creature.planner`; only the model-facing code stays in `creature.ml`.
- `creature.planner`: `ScenePlanner` (entry point used by `FullAppraisal.enforcePlanner`: keep the plan or make a new one, switch off on failure); `RolloutSearch` (the beam search); `SceneModelStep` + `ModelBatch` + `ModelOutputs` (one batched model call and its outputs applied to the scenes); `PlanChoice` (values per first (act, target), tie-breaking, best rollout, path); `KeptPlan` + `PlanValidity` + `PredictionComparison` (the kept steps and the rule that keeps them); plain data `SceneState`, `SceneObjects`, `PlanNode`, `Expansion`, `PlanStep`, `PredictionMatch`, `PlannerDecision`, `ScenePlan`, `CandidateValue`, `PlanReason` (the `planner_values.reason` codes), `PlanCost` (benchmark counters).
- `creature.ml`: `SceneEncoding` (types, acts, slot building and deduplication, `featurise`; shared with `SceneShadow`), `SceneHistory`, `SceneModelExtension` with `SceneModelScales`.
- Naming and method length in `creature.planner` are checked by Checkstyle in `mvn test` (`config/checkstyle/planner-rules.xml`).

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

## Correction (2026-12-17): the 90% sleeping did not reproduce on CCAD
The same image code (preview `sha-cfbd9d2`, one trial per arm, seed 20300, 12 minutes) on CCAD x86 (`a6_planner_ccad`) gives for planner v3: SLEEP 41.8% (5 creatures) and 37.2% (1 creature), EAT 3.1% and 2.9%, hunger >= 4 in 24% and 10% of decisions (arbiter: SLEEP 29.6% / 28.7%, EAT 2.0% / 2.1%, hunger >= 4 18% / 11%), with fresh plans of 125 / 162 ms and 68% of cycles using a kept step. Locally in the aarch64 container the creatures sleep 100% of their cycles from about cycle 1,000 to 4,000 in both the 5- and the 1-creature runs, and not on CCAD. The models themselves are not the difference: real logged scenes and a 900-row batch give the Python outputs in the aarch64 container (optimizer on and off) and on the Mac. The cause is not found (timing, thread scheduling, a long-sleep attractor of the planner with the plan-keeping rule are candidates), so **"the corrected planner sleeps" is not a finding**; one trial per arm on one seed cannot separate platform from chance. Planner v4 on x86 takes 128-321 ms per fresh plan (usable) and ran 1,609 / 8,354 cycles per creature in 12 minutes.

## Models v5 and v6 (2026-12-17)
`plannerModel` (and `sceneShadowModels`) also accept `v5` and `v6`, the scene models retrained on the corrected world with one slot per object and the sense flags (`docs/experiments/a6_scene_v5_recipe.md`, `docs/reports/a6_scene_v5_report.md`). No other setting; v3/v4 unchanged.
- **Exported:** seed 0 of each (`ml/checkpoints/a6_scene_v5_s0`, `a6_scene_v6_s0`) by `ml/scene/export_objects.py` to `src/main/resources/models/scene/v5|v6/` (`scene_model.pt`, `scales.json`), same wrapper signature and one-output-head replacement as `ml/scene/export.py`, with 14 numbers per slot. v5 reads one cycle of history (as v3), v6 the 24-cycle window (as v4).
- **How the scene differs from v3/v4** (`ObjectSceneEncoding`, the Java twin of `ml/scene/data_objects.py`): v3/v4 keep an object's first entry and drop the others (`SceneEncoding`); v5/v6 merge all entries of an object (one per sense: SEEING, SMELLING, TOUCHING, from `Perception.state`) into one slot with flags `sees`, `smells`, `touches` (all 0 for the self entry); geometry from the object's first sight or smell entry in rank order, else the touch placeholder (distance 0, angle 0, so cosine 1); contact if any entry is within contact distance; objects in the order of their first entry, target first in each model row. Feature row: the 11 numbers of v3/v4 followed by the three flags. Entries without an id or of an unknown type are left out, as the Python builder leaves them out. The planner's scene keeps at most 12 objects in first-entry order (as for v3/v4).
- **Rollouts:** as in the Python evaluation of v5/v6: every object is moved by the model's prediction and may disappear; the sense flags are not predicted and stay as they were in the plan's first scene; a dropped object leaves the scene (flags included).
- **Execution entry:** the planner chooses an (act, object), the creature executes an `Action` on one entry of its own candidate list. With v5/v6 that is the entry whose geometry the slot uses: the object's first sight or smell entry in rank order, else its touch entry (or the self entry). Its rank is the decision's rank and the logged `planner_values.target_rank`; a kept step is found again by the same rule (`PlanValidity.rankOf`), and the comparison of predicted against observed changes reads the object as its merged slot. The affordance rules at the first depth are applied to that entry's geometry, so the act chosen is one the creature allows on the entry it executes it on. The persisted tables are unchanged.
- **Tests:** module parity on random inputs (`SceneShadowParityTest`); real-scene parity on 96 validation cycles of `a6_collect2` trial 7 (`SceneShadowObjectScenesTest`, fixture from `analysis/diagnostics/a6_java_parity_fixture_objects.py`: Java rebuilds the scene from the raw entries and matches the Python feature rows and the v5/v6 outputs within 2e-3; 0 mismatches); encoding unit tests on the design example (`ObjectSceneEncodingTest`, `ObjectSceneInputTest`); a golden characterisation for v5/v6 (`ScenePlannerObjectCharacterisationTest`, `scene_planner_objects_golden.txt`, a regression guard recorded from this implementation, not an independent reference; the v3/v4 golden is unchanged); the creature-harness run with v5/v6 (`ScenePlannerFunctionalTest`).
- **Speed** (Mac, `ScenePlannerBenchTest`, 5 seen objects, depth 10 beam 2): v3 33 ms, v4 116 ms, v5 40 ms, v6 78 ms per plan.

## Cost per plan (2026-12-23): v6 history encoded once per scene
No change to the search, the value, the plan-keeping rule, the settings or the logged tables. v3, v4 and v5 run as before.

**What was optimised.** All rows of one node of the search share one 24-cycle window, but the v6 transformer encoded it again for every row. `ml/scene/export_planner.py` exports the model in two parts, `scene_history.pt` (window -> history vector) and `scene_body.pt` (the rest), and the planner encodes the histories of all nodes of a depth in one call (`HistoryEncoder`, `EncodedHistories`), then copies each node's vector to its rows. `scene_model.pt` is unchanged and still what the shadow and the parity tests load.

**Result** (`ScenePlannerBenchTest`, depth 10, beam 2, ms per plan, two runs each on a laptop with other work running; rows and model calls unchanged; "calls" does not count the encoder's):

| Model | Rows / calls | Mac before | Mac after | aarch64 container before | container after |
|---|---|---|---|---|---|
| v5 | 6440 / 10 | 40, 43 | 39, 40 | 100, 104 | 99, 100 |
| v6 | 2155 / 10 | 75, 76 | 41, 41 | 233, 254 | 153, 160 |

CCAD (x86) was not measured.

**Same outputs.** Encoder + body equals the unsplit model exactly on a 900-row batch (same batch size). In the planner the encoder runs on fewer rows than the body, so the last float bits differ. On the golden scenario the decisions are identical; plan values differ by at most 4.7e-7, the correlation by 3.6e-7, and the logged `ePlan` by 1.1e-5 on a value of 36. The v3/v4 golden is byte-identical. The v5/v6 golden file was not regenerated; its comparison now allows 1e-5 (relative above 1).

**Tried and dropped:**
- `torch.jit.freeze` (v5, v6 unsplit and split): identical outputs, loads on both platforms, but 2-3% on the Mac with overlapping quartiles and nothing measurable in the container.
- `torch.jit.optimize_for_inference`: outputs differ by up to 2.1e-5 (v6), and slower than plain in the container for v5 and the body.
- `-Dai.djl.pytorch.num_threads=1`: single small matrix products get much faster in the container, but whole plans get slower (v5 100 -> 220 ms; split v6 about 200 -> 218 ms; v5 on the Mac 39 -> 85 ms).
- Tracing under `torch.no_grad()`: the trace takes another attention operator, about twice as slow (unsplit v6 on the Mac 74 -> 115 ms). Export with gradients enabled, as `export_objects.py` does.

**Seen, not addressed:** in the aarch64 container the history encoder is still most of v6's extra cost. A batched matrix product (`bmm`, 18 x 25 x 64) takes 8.6 ms there against 0.11 ms on the Mac with the default thread count.
