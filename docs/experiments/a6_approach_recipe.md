# Recipe: the approach-commitment collection run (data with long approaches)

Epic #139 · Written 2026-12-16, **before any run** · Follows the independent review (`docs/reports/a6_review_opus.md`, F5 and F6) and the researcher's go-ahead · Specs `experiments/a6_approach_pilot.yml` (local pilot) and `experiments/a6_approach.yml` (CCAD) · Data: `ml/data_a6_approach_pilot`, `ml/data_a6_approach`, HF `a6_approach_pilot/`, `a6_approach/`.

## Why
The standard creature almost never approaches the same object for more than three cycles in a row (no run of 8 or more in `a6_collect`). A planner will chain APPROACH for 10 to 20 steps, so the scene model's long rollouts cannot be checked on the data we have; the far-object and far-near tests rolled it up to 40 steps with no such data to compare against, and 41% of far rollouts lost the target. This run creates long approaches from the real simulator so the rollouts can be tested, and so the model can be trained on them if needed.

## What changes (and nothing else)
`a3_kal` in the plants world as in `a6_collect` (sleep lock and action tendency off, exploration 0.15, the per-cycle transition log), plus **approach commitment**: after the arbiter picks APPROACH on an object, with probability 0.5 the creature keeps approaching that object every following cycle until contact, until the object leaves the candidate set, or for at most 40 cycles. The executed action replaces the arbiter's pick exactly as the sleep gate does; in `arbitration_decisions` the forced cycles read `executed_source = OTHER_CANDIDATE` (the sleep lock is off, so nothing else overrides). Setting `approachCommitment` (default 0 = off) and `approachCommitmentMaxCycles` (default 40). This is a data-generating device, not a behaviour of the standard creature, and the data say so.

## Design
- **Pilot (local, UI on):** 2 trials, `mid` density (apples x0.5), 20-minute cap, seeds 20100-20101. Image built from this branch.
- **Run (CCAD):** the three food densities of `a6_collect` (dense, mid, sparse), 8 seeds each (20100-20107, disjoint from every earlier run), 30-minute cap, 5 creatures per trial: 24 trials. The split of these trials between training and held-out evaluation is **not decided here**; it is decided after the pilot and with the researcher.

## What the pilot reads (all descriptive, n = 2 trials)
| # | Check |
|---|---|
| P1 | The new tables extract; the number of runs of consecutive APPROACH decisions on the same target of length 1, 2, 3, 5, 10, 20, 30, 40, per trial |
| P2 | Forced cycles: share of decisions with `executed_source = OTHER_CANDIDATE` and executed action APPROACH; how commitments end (contact, target left the candidates, maximum) |
| P3 | Target types of the committed approaches (food, gray, cactus, aloe) |
| P4 | Survival and feeding against the `a6_collect` creatures of the same density (cost of the device; descriptive) |
| P5 | Hunger levels reached (share of decisions at hunger >= 4), to see whether the committed approaches change the coverage of hungry states |

## Not decided here
The use of this data to choose between the models (v3 and v4), and any cutoff for that choice. The researcher judged there is not yet enough information to fix a rule; it will be written, with the researcher, after the pilot and before the models are scored on this data. Trial 8 of `a6_collect` stays closed.
