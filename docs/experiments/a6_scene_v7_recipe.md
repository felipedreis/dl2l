# Recipe: the simplest creature (hunger, sleep, pain), its data, model v7 and the planner test

Epic #139 · Written 2026-12-29, before any run · **Approved by the researcher 2026-12-29** · Replaces `a6_collect3_recipe.md` (its pilot did not fill the cells).

## 1. Why, and what this may bias
Test the planner with the simplest creature (`simulations/simplest_creature.conf`): tedium is disabled (`simulation.activeEmotions`) and the
OBSERVE action is not offered (`simulation.disabledActions`), neither to the choice nor to the planner.
The decision comes after a test result: v6 used tedium to predict hunger (`a6_v6_cactus_note.md`). The report must say so. It is a change of
the creature, for both arms. Results with tedium are not comparable with these.

## 2. Collection
`experiments/a6_collect4.yml`: the design of `a6_collect2`, with the simplest creature: `a3_kal`, exploration 0.15, three food densities, 5 creatures, 60-minute cap, transition
log on, initial drives at the minimum (no random start). **New seeds 21100-21107**: train 21100-21105, validation 21106, offline test 21107
(stays closed). Cactus and aloe as before (140 each).

Read before training (descriptive): tedium stays at 0.18 in every row; no row has the act OBSERVE; rows per hunger range (below 2, 2-4, 4-6, 6 or more); rows per
object and act; deaths and survival per density, compared with `a6_collect2`.

## 3. Model
v7: the architecture, settings and 12 epochs of v6, trained on the new data only, seeds 0, 1, 2; seed 0 is shipped. The tedium input is
constant. No v6 file is changed.

## 4. Offline gate (validation seed 21106)
- **G1.** Rows where the target is a cactus in contact, asked for EAT: in every hunger range with at least 100 rows the mean predicted change
  of hunger is above -0.01.
  Which seed (added 2026-12-29, approved by the researcher, before any gate was computed): seed 0, the shipped model, decides G1.
  Seeds 1 and 2 are reported; if they do not agree with seed 0, the report says that the result depends on the seed.
- **G2.** The squared error of hunger, sleep and pain and the geometry error of v7 (mean of 3 seeds) are lower than those of the baseline that
  predicts no change (`copy`).
  Definitions (added 2026-12-29, before any gate was computed; script `analysis/diagnostics/a6_v7_gate.py`): each of the three drives must
  be lower on its own; the geometry error is the mean squared error of the three geometry targets (distance change / VISION, change of
  sin, change of cos) over the slots that carry them.

Reported, not gating: the largest predicted change of tedium (expected close to 0, because the target is always 0).

If the gate fails, the result is reported and the study stops.

## 5. Planner test
Arbiter against planner v7, both with the simplest creature, one creature per run, **seeds 20900-20929**, the world and cap of `a6_planner_v6_arbiter`,
nodes c7, c8 and c10, one image. Primary: cognitive cycles lived; food per 1000 cycles; same reading rule. **One round:** no further change of
model or data after it.

## 6. Order
Java setting (and pull request update) → collection → prepare and train → gate → register `v7` in Java → planner test.

## 7. Collection reads (2026-12-29, trials 1-7; trial 8 not read)
CCAD array jobs 4527, 4535 and 4538, image `sha-f4fc05e`, 24 of 24 trials. Script: `analysis/diagnostics/a6_collect4_reads.py`.

- 6,689,634 rows (`a6_collect2`: 1,278,680). Tedium is 0.18 in every row. No row has the act OBSERVE.
- Rows per hunger range, all densities: below 2: 5,862,884; 2-4: 641,308; 4-6: 139,920; 6 or more: 45,522.
- Rows of cactus EAT: 39,978 (`a6_collect2`: 9,131).

| density | deaths of 35 | median seconds observed | `a6_collect2` deaths | `a6_collect2` median |
|---|---|---|---|---|
| dense | 7 | 3,599 | 35 | 515 |
| mid | 23 | 1,855 | 35 | 226 |
| sparse | 35 | 769 | 35 | 203 |

The simplest creature lives much longer. The cause was not studied.

## 8. Offline gate result (2026-12-29): passed
`python3 -m analysis.diagnostics.a6_v7_gate`, 649,285 validation rows.

- **G1.** Seed 0 (deciding): mean predicted change of hunger +0.0011 to +0.0013 in the four hunger ranges (5,259 rows at 6 or more). Seeds 1 and 2 agree.
- **G2.** v7 (mean of 3 seeds) / `copy`: hunger 1.3e-05 / 5.4e-04; sleep 1.3e-05 / 8.7e-05; pain 6.7e-04 / 1.8e-03; geometry 0.0099 / 0.0144.
- Largest predicted change of tedium: below 1e-12.

## 9. Pilot for the time limit (written 2026-12-29, before the pilot; approved by the researcher)
The test world has a limit of 30,000 cycles or 140 minutes. If many creatures reach it, cycles lived cannot separate the arms.
`experiments/a6_single_simplest_pilot.yml`: arbiter only, the simplest creature, 6 trials, seeds 21200-21205 (not test seeds), nodes
c7, c8, c10. Read: how many trials reach a limit, and the cycles lived of the others. The limit of the test is fixed after this and
before the test. `v7` is not used, so the reading cannot favour the planner.

Result (2026-12-29, array job 4552, image `sha-a5fd184`): 6 of 6 creatures died of hunger, after 4,460 to 5,800 decisions (152 to 196
seconds). No trial came near the limit of 30,000 cycles or 140 minutes. **The limit of the test stays as written.**

## 10. Planner test result (2026-12-30)
Array jobs 4560 (arbiter) and 4570 (planner v7), image `sha-c221591`, 30 of 30 pairs, no late planner trial. Cycles lived +685
(95% interval 91 to 1,270): supported. Food per 1000 cycles +0.459 (0.154 to 0.761): supported. Report:
`docs/reports/a6_planner_v7_arbiter_report.md`. The round is over: no further change of model or data in this study.
