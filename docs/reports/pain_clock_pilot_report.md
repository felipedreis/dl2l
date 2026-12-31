# Pilot: the rate of pain recovery

## Purpose

Choose a recovery rate that gives a pain that the creature can feel, but that does not stay near the maximum (`docs/experiments/pain_clock_pilot_recipe.md`).

## Assumptions

The runs keep about 30 cognitive cycles per second. Arbiter only, simplest creature, 6 runs for each condition, local.

## Hypothesis

None. This is a pilot. A rate is usable if at most 10% of the decisions have pain above 2 (mean of the runs) and the median pain at the decision after a bite is at least 0.5.

## Results

### Pain over time

![Pain over time](figures/pain_clock_pilot/01_pain_over_time.png)

Pain at each decision. One row for each seed.
### Pain levels

| condition | decisions above 0.205 | above 2 | median | 95th percentile | maximum | bites | median pain after a bite | usable |
|---|---|---|---|---|---|---|---|---|
| old pain | 18.8% | 0.4% | 0.20 | 0.56 | 4.69 | 96 | 0.79 | yes |
| on the clock, 0.05 | 30.5% | 0.0% | 0.20 | 0.50 | 1.85 | 96 | 0.90 | yes |
| on the clock, 0.02 | 70.1% | 14.8% | 0.50 | 3.02 | 5.84 | 120 | 1.52 | no |
### Pain and hunger of one run

![Pain and hunger of one run](figures/pain_clock_pilot/02_pain_and_hunger.png)

The run with the median life (the longer of the two middle runs).
### Behaviour (descriptive)

| condition | EAT cactus when in contact | aloe EAT | with raised pain | longest cactus stay, share of life | meals | cycles lived |
|---|---|---|---|---|---|---|
| old pain | 0.7% | 34 | 0 | 0.48 | 3.7 | 5,314 |
| on the clock, 0.05 | 0.7% | 52 | 3 | 0.49 | 3.7 | 5,308 |
| on the clock, 0.02 | 0.8% | 67 | 13 | 0.41 | 6.0 | 5,924 |

6 runs are too few to compare lives or meals.
### Validity

| condition | seed | cycles | median cycle (ms) | cause of death | contact pain events | above 2 | valid |
|---|---|---|---|---|---|---|---|
| old pain | 21300 | 6,201 | 31 | hunger | 644 | 0.0% | yes |
| old pain | 21301 | 4,821 | 31 | hunger | 617 | 0.0% | yes |
| old pain | 21302 | 4,581 | 31 | hunger | 656 | 0.0% | yes |
| old pain | 21303 | 4,721 | 31 | hunger | 662 | 0.0% | yes |
| old pain | 21304 | 6,281 | 31 | hunger | 877 | 0.1% | yes |
| old pain | 21305 | 5,281 | 31 | hunger | 954 | 2.6% | yes |
| on the clock, 0.05 | 21300 | 4,441 | 31 | hunger | 174 | 0.0% | yes |
| on the clock, 0.05 | 21301 | 4,821 | 31 | hunger | 175 | 0.0% | yes |
| on the clock, 0.05 | 21302 | 7,141 | 31 | hunger | 289 | 0.0% | yes |
| on the clock, 0.05 | 21303 | 4,581 | 31 | hunger | 213 | 0.0% | yes |
| on the clock, 0.05 | 21304 | 5,261 | 31 | hunger | 229 | 0.0% | yes |
| on the clock, 0.05 | 21305 | 5,601 | 31 | hunger | 254 | 0.0% | yes |
| on the clock, 0.02 | 21300 | 7,021 | 31 | hunger | 250 | 29.4% | yes |
| on the clock, 0.02 | 21301 | 5,621 | 31 | hunger | 200 | 12.0% | yes |
| on the clock, 0.02 | 21302 | 5,521 | 31 | hunger | 189 | 11.6% | yes |
| on the clock, 0.02 | 21303 | 5,381 | 31 | hunger | 247 | 5.2% | yes |
| on the clock, 0.02 | 21304 | 6,261 | 31 | hunger | 258 | 3.3% | yes |
| on the clock, 0.02 | 21305 | 5,741 | 31 | hunger | 245 | 27.5% | yes |

## Analysis

**The rule selects 0.05.** All 18 runs are valid (all died of hunger, 31 ms per cycle).

- **0.05 is usable.** No decision has pain above 2, and the median pain at the decision after a bite is 0.90. The pain of a bite stays visible:
  the median is 0.70 after 10 cycles and 0.30 after 20 cycles.
- **0.02 is not usable.** The mean share of decisions with pain above 2 is 14.8%; the limit is 10%. Four of the six runs are above 10%
  (11.6% to 29.4%). In the figure, pain builds up for thousands of cycles in some runs, because new touches come before the recovery ends.
  The replay in the plan predicted 8%, which was too low. For 0.05 it predicted 0%, which agrees.
- The limit of 10% was a judgement, and 6 runs are few. The researcher decides.

**The old pain is a comparison, not a candidate.** Its "yes" in the table is valid for this computer only. The table below was made after the
results (post hoc), from the raw recovery rows of earlier arbiter runs with the same creature and the old pain.

| old pain, arbiter | runs | bites | time for one recovery step | bites with pain above 0.205 at the next decision | median pain at the next decision |
|---|---|---|---|---|---|
| this pilot, local computer | 6 | 96 | 0.83 ms | 99% | 0.79 |
| `a6_single_simplest_pilot`, CCAD | 6 | 95 | 0.19 ms | 42% | 0.20 |
| `a6_planner_v7_arbiter`, CCAD | 30 | 505 | 0.15 ms | 19% | 0.20 |

So the old pain was a different pain on each computer: the 140 steps that remove a bite take about 116 ms here and about 21 ms on CCAD. Why the
loop is slower here was not studied. Two consequences:

- The statement in the plan and in the v7 notes that a bite is gone in about 25 ms is correct for CCAD, not for local runs.
- Local and CCAD runs with the old pain are not comparable where pain matters. (The 12% in `a6_v7_cactus_note.md` is for the planner and uses
  another definition, so do not compare it with this table.)

**Not shown by this pilot.** It does not show that the creature behaves better. The arbiter eats a cactus in contact equally rarely in all conditions
(0.7% to 0.8%), and the longest stay near a cactus is similar (0.41 to 0.49 of life). EAT of aloe with raised pain is rare: 0, 3 and 13
decisions. The planner was not run: v7 learned from data with the old pain.
