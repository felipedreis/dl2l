# Recipe: the scene-model planner inside the creature (local pilot)

Epic #139 · Written 2026-12-16, **before the run** · Plan `docs/plans/a6-planner-in-creature.md` · Spec `experiments/a6_planner_pilot.yml` · Data `ml/data_a6_planner_pilot`, HF `a6_planner_pilot/` · Smoke test first: `experiments/a6_planner_smoke.yml` (3 minutes, only to see that inference runs in the container image).

## What runs
Three conditions, one trial each, same world and seed (20300), 5 creatures, mid food density, 12-minute cap: `arbiter` (the a6_collect creature), `planner_v3` and `planner_v4` (the scene model chooses; depth 10, beam 2, discount 0.95). An exploration of what the planner does, not a test: nothing is scored pass/fail and no model is chosen. Trial 8 stays closed.

## What is read (descriptive; the arbiter arm is the reference)
| # | Question |
|---|---|
| R1 | Does it run, and what does it cost: plan rows at every decision, time per plan, decisions per creature-minute against the arbiter arm |
| R2 | What does it do: share of each act, lifetime in cycles, EAT per 1,000 cycles and which objects were eaten, hunger levels reached |
| R3 | How often it differs from the arbiter's own pick (executed source `OTHER_CANDIDATE`), and which acts it substitutes |
| R4 | What the values look like: spread between the best and the second-best first act, share of ties, value of APPROACH against EAT by distance to the nearest food |

## Not decided here
Whether the planner is any good, depth / beam / discount (beam and discount are untuned defaults), v3 against v4, and any use of the result beyond looking at it.
