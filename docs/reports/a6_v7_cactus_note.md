# Why planner v7 eats cactus

Epic #139 · 2026-12-30 · Made after the results of `a6_planner_v7_arbiter` were seen. Not pre-registered. No new run.
Script: `analysis/diagnostics/a6_v7_cactus_probe.py` (sections 2 and 3). The numbers of sections 1 and 4 come from queries on the run data.

**Short answer.** It is not the error of v6. v7 knows that a cactus bite does not feed and that it hurts. But the pain goes away fast,
and the value of a 10-step plan gives almost no cost to a pain that goes away inside the plan. The planner is then almost indifferent
between the acts on a cactus, and takes EAT about one time in four.

## 1. The behaviour
| arm | decisions with a cactus in contact | EAT cactus, share of these |
|---|---|---|
| arbiter | 44% | 0.7% |
| planner v7 | 49% | 24.5% |

For new plans on a cactus in contact, the planner chose its four acts almost equally: EAT 4,968, WANDER 4,636, ESCAPE 4,562, AVOID 4,491.
Of the 21,830 cactus EAT decisions, 16,862 (77%) were later steps of a kept plan.

## 2. The model is right about hunger, also in the states of the planner
On the 81,124 decisions of the run with a cactus in contact as target, the predicted change of hunger for EAT is +0.0004 to +0.0015 in every
hunger range, for the three seeds. So gate G1 also holds in the states that the planner reached. The model predicts pain for EAT (+0.09 to
+0.13). The value of the first step alone puts EAT last (seed 0, shipped):

| hunger | V of one step, EAT | V of one step, best other act |
|---|---|---|
| below 2 | -0.0249 | +0.0033 |
| 2-4 | -0.0125 | +0.0008 |
| 4-6 | -0.0080 | -0.0007 |
| 6 or more | -0.0061 | -0.0009 |

One error was found: when pain is already above the floor, the model predicts +0.29 for EAT, and the true mean is -0.04 (1,825 rows). This error
makes EAT look worse, so it does not explain the behaviour.

## 3. The 10-step value removes the difference
V of one step is d(H) - d(H+K). In a sum over steps, a pain that rises and then goes away cancels. Only the discount (0.95 per step) leaves a
cost, about 5% of the one-step difference if the pain goes away in the next step.

| hunger | one-step difference, EAT - best other | 5% of it | saved plan values, EAT - mean of the others: median | mean |
|---|---|---|---|---|
| below 2 | -0.0283 | -0.0014 | -0.0003 | -0.0052 |
| 2-4 | -0.0134 | -0.0007 | -0.0001 | -0.0010 |
| 4-6 | -0.0073 | -0.0004 | -0.0001 | -0.0006 |
| 6 or more | -0.0052 | -0.0003 | -0.0001 | -0.0004 |

The saved differences have the size that this explanation gives, but not its exact values. They are so small that small differences between
plans decide: EAT has the highest value of the acts on the cactus in 25% of the new plans.

## 4. Why the pain goes away so fast
A bite adds 0.7. The body then removes 0.005 per message that it sends to itself, down to 0.2, without a wait for the cognitive cycle
(`HomeostaticRegulation.triggerImmuneResponseIfNeeded`). In a sampled bite, this removed about 6 steps per millisecond. The median time between
decisions is 30 ms. At the next decision, 88% of the bites do not show a rise of pain above 0.3. So the speed of this recovery depends on the
speed of the computer, not on the time of the creature.

The same limit is in the training data: 34% of the cactus bites there show the rise at the next decision, against 12% in the run.

## 5. What is not known
- The plan steps after the first are not saved, so the cancellation inside each plan was not observed directly.
- It was not tested if cactus eating shortens life. Pain does not kill, and all creatures died of hunger.
- L2 also makes pain cheap at high hunger (section 2). How much of the behaviour comes from this was not separated.

## 6. Possible changes (not done; the v7 study is closed)
1. Make pain recovery follow the cognitive cycle, not the message speed. This changes the creature, for both arms, and needs new data.
2. Give a cost to the time spent in pain (for example the sum of d(H) over the plan, not the sum of its changes). This changes the
   value of the planner only.
