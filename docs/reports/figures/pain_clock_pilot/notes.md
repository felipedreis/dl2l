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
