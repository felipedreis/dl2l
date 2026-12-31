# Why planner v6 eats cactus

Epic #139 · 2026-12-28 · Made after the results of `a6_planner_v6_arbiter` were seen. Not pre-registered.
Script: `analysis/diagnostics/a6_v6_cactus_probe.py` (the main numbers of section 2). The other numbers come from queries on the run data.

## 1. The behaviour
Cactus never lowers hunger and always adds pain (0.7). v6 had 15,428 cactus EAT outcomes against 483 for the arbiter. At 3,630 new plans
that chose "EAT cactus", the median plan value was +0.0099, above the other first acts on the same scene. The search did what the model said.

## 2. The model error at high hunger
| rows: EAT on cactus, hunger >= 6 | predicted change of hunger (true: about 0) |
|---|---|
| training data | +0.0012 |
| planner creatures of the run | -0.0691 |
| run rows with the tedium of training rows | +0.0017 |
| training rows with tedium set to 0.2 | -0.045 |

The training data (`a6_collect2`, trials 1-6) has 70,271 rows with hunger >= 6. **None of them has tedium below 2.** All 21,341 such rows of the
run have tedium below 2. The model never saw "very hungry and not bored". There it predicts that EAT on a cactus lowers hunger.
The planner creatures wander much (47% of decisions), and WANDER lowers tedium. So they move into states that the training data does not have.

## 3. What this does not explain
- At hunger below 4 the model predicts no relief, but cactus EAT is still about 6% of decisions. Most fresh plans there have a negative value
  (all options look bad, and EAT cactus is the best of them). The cause was not found.
- About half of the new cactus plans are at hunger 5 or more; the error above applies mainly to these.

## 4. Possible next steps (not done)
- Measure the model error for all acts in states that the training data does not have, not only cactus.
- Add training data from states with high hunger and low tedium (for example from the planner creatures of this run), then train again.
- Check the cactus decisions at low hunger.
