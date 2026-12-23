# Recipe: long rollouts of v3 and v4 on the approach-pilot data (descriptive)

Epic #139 · Written 2026-12-16, **before the run** · Script `analysis/diagnostics/a6_long_rollout.py` · Data `ml/data_a6_approach_pilot` (2 trials, 10 creatures, approach commitment 0.5; never used to train either model) · Models: v3 (3 seeds), v4 (2 seeds), the checkpoints of the comparison; trial 8 stays closed.

## Purpose
First look at how the scene models behave when rolled APPROACH by APPROACH over 10-20 steps, on runs the real creature made. It scores nothing as pass/fail and does **not** choose between v3 and v4: the rule for that is written with the researcher, later, after the CCAD run. The pilot has 10 creatures, so every number is read next to its baselines and its seed spread.

## What is measured
Rows: starts of runs of at least 10 consecutive APPROACH decisions on the same target (they all end in contact because the device forces it; this is conditioned on success, and said so). Each model is rolled APPROACH from the scene at the start of the run, target in slot 0, with its own predicted scene fed back.
1. **Distance error** after 1, 2, 3, 5, 8, 10, 12, 15 steps (mean absolute error of the target's distance to the real one) against two baselines: nothing changes, and a constant step (mean one-step reduction of train APPROACH rows far from contact).
2. **Contact**: the step at which the model first predicts contact against the real step (the length of the run); the share of runs where the model predicts contact within 3 steps of the real one; the share of rolls that predict contact before step 5 (false early contact) and never within 25 steps.
3. **Target loss**: on the long runs (the target stays, by construction) the share of rolls where the model predicts the target gone; on runs of length 3-9 (where the real target is gone in most) the share where the real and the model's alive flag at the end of the run agree.
Per seed, then the seed range; no interval is a rule.

## Not decided here
Any cutoff, or what to do with a result. Writing it, and the score on the CCAD data, wait for the researcher.
