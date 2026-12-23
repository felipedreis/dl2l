# Report: why do the neural scene models miss the tedium floor? (validation trial 7)

Epic #139 · Code: `analysis/diagnostics/a6_tedium_diagnosis.py`, `a6_tedium_figure.py` · Data: `docs/reports/figures/a6_tedium/diagnosis.json` · Models: v3 and v4 (seed 0 each), a gradient-boosted reference refitted on the drive rows.
A diagnosis, not a test: no model was trained. No pass/fail rule.

**In short.** The simulator's tedium rule is exact and simple, but it has a sharp corner. The neural models round the corner (v3) or ignore the tedium level and read the history instead (v4), and they are also off by a small amount everywhere, even where the rule is a plain constant. A tree model has neither problem: it cuts at the corner and returns exact constants.

## What the simulator does
Per act, the change of tedium is an exact constant: APPROACH, AVOID, EAT and ESCAPE +0.02; OBSERVE +0.05; SLEEP 0 (100% of rows at the median for each). WANDER is -0.05, **but tedium is never pushed below a floor of 0.18**: above 0.23 the change is exactly -0.05; between 0.18 and 0.23 it is `0.18 - tedium` (a ramp); at or below 0.18 it is 0. In validation 21% of WANDER rows have a change of 0 because the creature sits at the floor.

## What the models do
![Tedium](figures/a6_tedium/tedium.png)

- **v3 rounds the corner.** Varying only the tedium level of the same WANDER decisions, its forecast bends smoothly: it starts to fall at 0.10 (the rule: 0 up to 0.18), is at -0.018 at the floor (rule 0) and only reaches -0.05 at about 0.29 (rule 0.23). The corner is a 0.05-wide ramp on a drive that runs from 0 to 8 and enters the model divided by 3.5, so the whole ramp spans 0.014 of the input; a smooth network does not resolve it.
- **v4 does not use the level.** Its forecast is flat at about -0.048 whatever the tedium level (even 0.10, where the rule says 0). It infers the clamp from the history (the previous change was 0, so this one is too), which works at the floor but not on the ramp, where its error is highest (0.0025).
- **The error is not only at the corner.** Rows within 0.05 of the floor (24% of rows) hold about 30% of v3's total tedium error; the other 70% is spread thinly over rows far from the floor, where the rule is a plain constant and v3 is off by 0.0006 to 0.0007 (the tree: 0.0003). So part of it is a precision limit: the loss measures tedium in units of its overall spread (0.031), where 0.0006 is a 2% error and the gradient to push it lower almost vanishes, the same reason hunger on routine cycles was loose.
- **The tree model** gets 0.00007 at the floor and 0.0002 to 0.0004 elsewhere, because a tree cuts at the corner and fits constants exactly.

## Reading
Two separate causes: (1) a **smoothness** limit at the corner (and v4's reliance on history instead of the level); (2) a **weak training signal** for small errors. Neither says anything against predicting the whole scene. What could address them, none tried: giving the drive level to the network at a finer resolution near the floor; measuring the tedium error in routine units (or with an absolute-error loss); or a model class that cuts sharply (trees, piecewise-linear units). Any of these would be a new model variant and needs its own pre-registration.

## Decision (researcher, 2026-12-16)
Nothing will be done about the tedium error. It is an accepted limit of the neural scene models (0.0012 to 0.0022 on a change of 0.05; no creature dies of it). The options above stay documented; any of them would need its own pre-registration if the planner turns out to need tedium exact.

## Limits
One seed per model in the response curve; the curve varies only the tedium input of WANDER decisions in the middle of the range (tedium between 0.5 and 1.5); the "share of the error" is for all acts together; the tree model is a reference with no rollouts.
