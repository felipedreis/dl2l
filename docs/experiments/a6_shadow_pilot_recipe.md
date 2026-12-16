# Recipe: v3 and v4 inside the creature, in shadow mode (local pilot)

Epic #139 · Written 2026-12-16, **before the run** · Plan `docs/plans/a6-scene-model-in-creature.md` · Spec `experiments/a6_shadow_pilot.yml` · Data `ml/data_a6_shadow_pilot`, HF `a6_shadow_pilot/`.

## What runs
Two conditions, one trial each (seed 20200, 5 creatures, 12-minute cap, mid food density, transition log on): `standard` (the a6_collect creature) and `commit` (the same with approach commitment 0.5). In both, v3 and v4 predict every candidate every cycle and the rows go to `scene_predictions`; the arbiter chooses as always. This is an exploration of the data, not a test: nothing is scored pass/fail and no model is chosen.

## What is read (descriptive)
| # | Question |
|---|---|
| S1 | Does it work and what does it cost: `scene_predictions` rows for both models at every decision cycle; decisions per creature-minute against `a6_collect` mid (the shadow's cost in speed) |
| S2 | Online one-step accuracy: for the act the creature really took, the model's prediction against what happened next (drive changes, still there, distance, contact), per model, next to the offline numbers of the comparison report |
| S3 | v3 against v4 on the same cycles: how far apart their predictions are, per act |
| S4 | What each model says each act does to each drive (mean predicted change by act type and drive level): whether the in-creature predictions look like what the simulator does |
| S5 | Acts the creature did not take: predicted changes for the afforded acts the arbiter passed over, next to the taken one. Only tabulated; no value function and no rule is applied |

## Not decided here
Whether any model should control actions, how a planner would use these predictions, and v3 against v4. Trial 8 stays closed.
