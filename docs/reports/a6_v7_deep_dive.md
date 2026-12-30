# Inside the runs: planner v7 against the arbiter

Epic #139 · 2026-12-30 · Data: the 60 runs of `a6_planner_v7_arbiter`. No new run. Script: `analysis/diagnostics/a6_v7_deep_dive.py`.

## Purpose
The test showed that the planner creature lives longer and eats more. This report looks at how: the drives in time, the places, the stays near a
cactus, and what follows a cactus bite.

**Descriptive.** The questions and measures were chosen after the results were seen. The intervals are not tests of a hypothesis. The long runs
are chosen by their result, so they are examples and not typical runs.

## Main points
1. **A cactus holds both creatures, and holds the arbiter longer.** The longest stay near one cactus is 53% of life for the arbiter and 28% for
   the planner. Of the 60 creatures, 57 died during a long stay near a cactus.
2. **The planner finds more food; it is not better at the bite.** Both arms eat almost every food item that they touch.
3. **The planner bites the cactus again and again.** After a bite, about one in three of its next few decisions is another bite.
4. **No arm uses aloe as medicine.** No aloe was eaten while pain was raised.

## 1. Drives in the long runs
![Hunger in the long runs](figures/a6_v7_deep_dive/01_hunger_long_runs.png)

Hunger rises at a constant rate (1.52 per 1000 cycles in both arms). Only meals lower it. So the length of a life follows from the hunger that
food removes (correlation 1.00 in both arms). Meals come in groups while the creature travels. They almost stop in the blue bands, where it
stays near one cactus. Each of these six lives ends in such a band.

![All drives of the longest run](figures/a6_v7_deep_dive/02_drives_longest.png)

- **Pain:** many short peaks for the planner, almost none for the arbiter. Pain is above 0.205 at 4.8% of the planner's decisions (arbiter 0.1%).
- **Sleep:** never above 0.47 in any run. Sleep has no visible role in these lives.

![All runs](figures/a6_v7_deep_dive/03_all_runs.png)

Without food a creature dies at about 4,460 cycles. Six arbiter creatures and one planner creature never had a meal that lowered hunger. Only 2
arbiter creatures and 3 planner creatures lived more than 7,000 cycles.

## 2. Places and stays near a cactus
![Paths](figures/a6_v7_deep_dive/04_paths.png)

The dense knots are stays near a cactus. The rows are the seeds of the longest run of each arm and the seed of a middle arbiter run. The last row
shows a seed where the planner did worse.

![Pairs](figures/a6_v7_deep_dive/05_pairs.png)

| measure (mean of 30 seeds) | arbiter | planner v7 | difference | 95% interval |
|---|---|---|---|---|
| longest stay near one cactus, share of life | 0.53 | 0.28 | -0.25 | [-0.34, -0.17] |
| places visited per 1000 cycles (cells of 100 x 100) | 7.5 | 10.7 | +3.2 | [1.1, 5.3] |
| path length per 1000 cycles | 5,587 | 4,828 | -758 | [-940, -590] |
| food items found per 1000 cycles | 0.98 | 1.44 | +0.45 | [0.09, 0.80] |
| meals per life | 3.9 | 7.2 | +3.3 | [0.8, 5.9] |

The planner moves less and sees more places. In 15 arbiter runs one cactus holds the creature for more than half of its life; for the planner,
in 1 run. In both arms, about 74% of all decisions have a cactus as target.

Long stays (500 cycles or more near the same cactus) are where a life is lost:

| | arbiter | planner v7 |
|---|---|---|
| share of life in long stays | 70% | 60% |
| cycles outside long stays, per life | 1,677 | 2,470 |
| meals per 1000 cycles, inside long stays | 0.11 | 0.12 |
| meals per 1000 cycles, outside long stays | 2.09 | 2.75 |
| creatures that died in a long stay | 30 of 30 | 27 of 30 |

So the planner gains in two ways: it has more time outside long stays, and it eats more often in that time.

| food (red and green apples), all runs | arbiter | planner v7 |
|---|---|---|
| items found (sensed) | 173 | 279 |
| items touched | 118 | 216 |
| meals that lowered hunger | 117 | 217 |

The advantage is in finding food and in reaching it (77% of the items found, against 68%). After contact there is no difference.

## 3. What follows a cactus bite
![Close-up](figures/a6_v7_deep_dive/06_close_up.png)

The 150 cycles with the most cactus bites in the longest run of each arm. The planner changes between EAT, WANDER, AVOID and ESCAPE on the same
cactus. Most bites leave no pain at the next decision (see `a6_v7_cactus_note.md`).

![After a bite](figures/a6_v7_deep_dive/07_after_bite.png)

- **Planner:** 34% of the decisions two steps after a bite are another bite. It falls to about 16% after 15 decisions and stays there.
- **Arbiter:** it bites again in less than 1% of the decisions. AVOID or ESCAPE follows in 57%.
- The arbiter line is based on 505 bites, the planner line on 21,830, so the arbiter line is noisy.

**Aloe after a cactus bite**

| | arbiter | planner v7 |
|---|---|---|
| aloe EAT decisions | 265 | 277 |
| of these, with pain above 0.205 | 0 | 0 |
| of these, 30 cycles or less after a cactus bite | 1 | 28 |

| aloe sensed, not in contact: share of APPROACH to it | arbiter | planner v7 |
|---|---|---|
| 30 cycles or less after a cactus bite | 13% (446) | 5% (7,986) |
| later | 15% (6,806) | 28% (4,531) |
| no bite before | 20% (1,678) | 36% (1,545) |

(Number of decisions in brackets.) The planner goes to an aloe less often just after a bite, not more. Two facts can explain this, and they were
not separated: the pain is already gone before an aloe can be reached, and the cactus is near and holds the creature. The body removes the pain
of a bite in about 25 ms, less than one cycle. So aloe has almost no value in this world.

## 4. Acts and hunger
![Acts by hunger](figures/a6_v7_deep_dive/08_acts_by_hunger.png)

With more hunger, both arms sleep less and use ESCAPE more. The EAT share of the planner rises from 5% to 19%, and above hunger 5 nearly all of
this (99%) is cactus. So the planner bites the cactus most when it is most hungry and has no food near.

## Analysis
The planner is better because it leaves a cactus earlier, sees more places, and so finds more food. It does this in spite of its cactus bites. The
runs with longer stays are the shorter lives in both arms (rank correlation -0.62 for the arbiter, -0.48 for the planner). This is
not proof of a cause.

The main limit of both creatures is the same: they stay near a cactus, almost do not eat there, and die
there.

**Not known**
- Why a cactus holds the creatures. All acts have a sensed object as target, and a cactus is never consumed. So a creature with only a
  cactus in view can act only on the cactus or on itself. This is a possible cause and was not tested.
- Why the planner leaves earlier.
- If the cactus bites shorten life. An EAT decision does not move the creature, so they can lengthen a stay.
