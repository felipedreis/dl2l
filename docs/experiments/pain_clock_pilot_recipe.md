# Recipe: pilot of the pain recovery rate

Epic #139 · Written 2026-12-30, before any run · Pilot approved by the researcher 2026-12-30 · Plan: `docs/plans/pain-recovery-on-the-clock.md`

## 1. Purpose
Until now a cactus bite was gone before the next decision, because pain recovered at the speed of the computer. The recovery now can follow the
cognitive cycle. This pilot looks for a rate that gives a pain that the creature can feel, but that does not stay near the maximum.
It is a pilot: it chooses a setting. It does not test a hypothesis about behaviour.

## 2. Design
`experiments/pain_clock_pilot.yml`: the simplest creature, **arbiter only** (exploration 0.03), one creature for each run, the test world.
Model v7 learned from data with the old pain, so the planner is not in this pilot.

| condition | recovery | contact pain |
|---|---|---|
| `pain_old` | loop (as before) | at each detector reply |
| `pain_r05` | on the clock, 0.05 per cycle | once for each touch |
| `pain_r02` | on the clock, 0.02 per cycle | once for each touch |

6 trials for each condition, seeds 21300-21305 (not used before). Local runs, one after the other, UI on. One smoke run (2,500 cycles, seed 20699; a first one of 600 cycles had no cactus contact) of `pain_r05` comes first.
The sample size is not from a power calculation: 6 runs of about 5,000 cycles give about 30,000 decisions for each condition, enough to
describe the pain level, but not to compare lives.

## 3. Assumptions
- Recovery, contacts and bites depend on time and behaviour, not on the computer, if the runs keep about 30 cycles per second. This is checked.
- The replay (plan, section 4) predicts for the arbiter: share of decisions above pain 2 of 0% (0.05) and 8% (0.02). It used the old behaviour.

## 4. Measures
1. **Pain over time**, for each run (the main figure).
2. Share of decisions with pain above 0.205 and above 2; median, 95th percentile and maximum.
3. Pain at the next decision after a cactus bite.
4. Descriptive: cactus share when a cactus is in contact, aloe EAT with pain above 0.205, longest stay near one cactus, meals, cycles lived.

## 5. Rule to choose the rate
A rate is **usable** if both are true, as the mean of the 6 runs:
- at most 10% of the decisions have pain above 2;
- after a bite, the median pain at the next decision is at least 0.5 (all bites together).

The limits are judgements, not measured values. If both rates are usable, take 0.02, because a pain that lasts longer is a stronger signal. If one is usable,
take it. If none is usable, report it and discuss. The researcher decides in all cases.

## 6. Validity
A run counts only if the creature died of hunger or sleep, or reached the cycle cap, and the median time between cycles is 28 to 40 ms.

## 7. Result (2026-12-31)
18 of 18 runs valid. By the rule, 0.05 is usable (0% of decisions above pain 2; median pain 0.90 after a bite) and 0.02 is not (14.8%; 1.52). The rule
selects **0.05**; the decision of the researcher is open. Report: `docs/reports/pain_clock_pilot_report.md`.
