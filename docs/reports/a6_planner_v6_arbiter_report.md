# Planner v6 against the arbiter, without a decision delay

## Purpose

Compare the v6 planner creature with the arbiter creature when the planner keeps up with the world (recipe: docs/experiments/a6_planner_v6_arbiter_recipe.md, epic #139).

## Assumptions

The planner settings and the value are untuned and the planner does not learn. The arbiter learns during its life. One creature per trial, mid density, cap 30,000 cycles, nodes c7, c8 and c10.

## Hypothesis

On fast nodes, v6 creatures live more cognitive cycles and eat more food per 1000 cycles than arbiter creatures of the same seed.

## Results

### Validity: decision delay

0 of 30 v6 trials have a 90th-percentile delay of 100 ms or more. The run can answer the question.
### Primary measures (all pairs)

![Primary measures (all pairs)](figures/a6_planner_v6_arbiter/primary.png)

| measure | arbiter mean | planner v6 mean | mean difference (v6 - arbiter) | 95% interval | pairs | hypothesis |
|---|---|---|---|---|---|---|
| cognitive cycles lived | 5419.000 | 5963.667 | 544.667 | [-26.017, 1085.350] | 30 | not decided |
| food per 1000 cycles | 0.692 | 0.986 | 0.294 | [0.040, 0.538] | 30 | supported |
### Secondary measures (descriptive)

![Secondary measures (descriptive)](figures/a6_planner_v6_arbiter/secondary.png)

| measure | arbiter mean | planner v6 mean | mean difference (v6 - arbiter) | 95% interval | pairs |
|---|---|---|---|---|---|
| share of life time at hunger >= 4 | 0.398 | 0.407 | 0.009 | [-0.029, 0.043] | 30 |
| SLEEP share of decisions | 0.181 | 0.182 | 0.001 | [-0.022, 0.024] | 30 |
| cactus share of EAT decisions | 0.489 | 0.934 | 0.444 | [0.381, 0.507] | 30 |
### Cause of death

| arm | hunger | sleep | cap | unknown |
|---|---|---|---|---|
| arbiter | 30 | 0 | 0 | 0 |
| planner_v6 | 30 | 0 | 0 | 0 |
### Trials

| seed | arm | node | median fresh plan (ms) | median delay (ms) | 90th percentile delay (ms) | processed share | cycles | cause of death |
|---|---|---|---|---|---|---|---|---|
| 20700 | arbiter | c10 |  | 0 | 1 | 1.00 | 5261 | hunger |
| 20700 | planner_v6 | c10 | 32 | 1 | 37 | 1.00 | 4581 | hunger |
| 20701 | arbiter | c7 |  | 0 | 1 | 1.00 | 5481 | hunger |
| 20701 | planner_v6 | c8 | 32 | 1 | 35 | 1.00 | 7281 | hunger |
| 20702 | arbiter | c7 |  | 0 | 1 | 1.00 | 5261 | hunger |
| 20702 | planner_v6 | c8 | 31 | 1 | 32 | 1.00 | 4461 | hunger |
| 20703 | arbiter | c7 |  | 0 | 1 | 1.00 | 6141 | hunger |
| 20703 | planner_v6 | c7 | 32 | 1 | 34 | 0.99 | 5661 | hunger |
| 20704 | arbiter | c7 |  | 0 | 1 | 1.00 | 5261 | hunger |
| 20704 | planner_v6 | c8 | 50 | 1 | 88 | 1.00 | 6541 | hunger |
| 20705 | arbiter | c8 |  | 0 | 1 | 1.00 | 5941 | hunger |
| 20705 | planner_v6 | c7 | 30 | 1 | 31 | 1.00 | 8961 | hunger |
| 20706 | arbiter | c8 |  | 0 | 1 | 1.00 | 5661 | hunger |
| 20706 | planner_v6 | c7 | 30 | 1 | 31 | 1.00 | 5461 | hunger |
| 20707 | arbiter | c8 |  | 0 | 1 | 1.00 | 4901 | hunger |
| 20707 | planner_v6 | c8 | 32 | 1 | 33 | 1.00 | 5641 | hunger |
| 20708 | arbiter | c8 |  | 0 | 1 | 1.00 | 6881 | hunger |
| 20708 | planner_v6 | c7 | 30 | 1 | 31 | 1.00 | 7541 | hunger |
| 20709 | arbiter | c7 |  | 0 | 1 | 1.00 | 4581 | hunger |
| 20709 | planner_v6 | c10 | 44 | 1 | 49 | 1.00 | 5061 | hunger |
| 20710 | arbiter | c8 |  | 0 | 1 | 1.00 | 5401 | hunger |
| 20710 | planner_v6 | c8 | 31 | 1 | 32 | 1.00 | 4781 | hunger |
| 20711 | arbiter | c7 |  | 0 | 1 | 1.00 | 4721 | hunger |
| 20711 | planner_v6 | c7 | 38 | 1 | 45 | 1.00 | 6801 | hunger |
| 20712 | arbiter | c10 |  | 0 | 1 | 1.00 | 5121 | hunger |
| 20712 | planner_v6 | c8 | 31 | 1 | 34 | 1.00 | 10241 | hunger |
| 20713 | arbiter | c8 |  | 0 | 1 | 1.00 | 4741 | hunger |
| 20713 | planner_v6 | c8 | 44 | 1 | 66 | 1.00 | 6061 | hunger |
| 20714 | arbiter | c7 |  | 0 | 1 | 1.00 | 8761 | hunger |
| 20714 | planner_v6 | c7 | 32 | 1 | 34 | 1.00 | 4721 | hunger |
| 20715 | arbiter | c8 |  | 0 | 1 | 1.00 | 5741 | hunger |
| 20715 | planner_v6 | c7 | 46 | 1 | 50 | 1.00 | 6741 | hunger |
| 20716 | arbiter | c8 |  | 0 | 1 | 1.00 | 6341 | hunger |
| 20716 | planner_v6 | c10 | 32 | 1 | 45 | 1.00 | 6141 | hunger |
| 20717 | arbiter | c7 |  | 0 | 1 | 1.00 | 5821 | hunger |
| 20717 | planner_v6 | c8 | 32 | 1 | 33 | 1.00 | 4681 | hunger |
| 20718 | arbiter | c7 |  | 0 | 1 | 1.00 | 5901 | hunger |
| 20718 | planner_v6 | c8 | 47 | 1 | 50 | 1.00 | 5121 | hunger |
| 20719 | arbiter | c7 |  | 0 | 1 | 1.00 | 5121 | hunger |
| 20719 | planner_v6 | c7 | 30 | 1 | 31 | 1.00 | 6601 | hunger |
| 20720 | arbiter | c8 |  | 0 | 1 | 1.00 | 6081 | hunger |
| 20720 | planner_v6 | c7 | 32 | 1 | 34 | 1.00 | 5501 | hunger |
| 20721 | arbiter | c8 |  | 0 | 1 | 1.00 | 4921 | hunger |
| 20721 | planner_v6 | c8 | 31 | 1 | 32 | 1.00 | 7221 | hunger |
| 20722 | arbiter | c10 |  | 0 | 1 | 1.00 | 5201 | hunger |
| 20722 | planner_v6 | c7 | 32 | 1 | 33 | 1.00 | 5061 | hunger |
| 20723 | arbiter | c8 |  | 0 | 1 | 1.00 | 4461 | hunger |
| 20723 | planner_v6 | c8 | 31 | 1 | 33 | 1.00 | 5461 | hunger |
| 20724 | arbiter | c7 |  | 0 | 1 | 1.00 | 4461 | hunger |
| 20724 | planner_v6 | c8 | 30 | 1 | 31 | 1.00 | 5861 | hunger |
| 20725 | arbiter | c8 |  | 0 | 1 | 1.00 | 4461 | hunger |
| 20725 | planner_v6 | c8 | 32 | 1 | 35 | 1.00 | 4921 | hunger |
| 20726 | arbiter | c7 |  | 0 | 1 | 1.00 | 4581 | hunger |
| 20726 | planner_v6 | c10 | 33 | 1 | 39 | 1.00 | 5261 | hunger |
| 20727 | arbiter | c7 |  | 0 | 1 | 1.00 | 5121 | hunger |
| 20727 | planner_v6 | c7 | 31 | 1 | 37 | 1.00 | 5621 | hunger |
| 20728 | arbiter | c7 |  | 0 | 1 | 1.00 | 5461 | hunger |
| 20728 | planner_v6 | c7 | 34 | 1 | 41 | 1.00 | 5321 | hunger |
| 20729 | arbiter | c8 |  | 0 | 1 | 1.00 | 4781 | hunger |
| 20729 | planner_v6 | c7 | 30 | 1 | 30 | 1.00 | 5601 | hunger |
### EAT outcomes by object (added after the results were seen)

| arm | object | EAT outcomes | lowered hunger | raised pain |
|---|---|---|---|---|
| arbiter | ALOE | 59 | 0 | 0 |
| arbiter | CACTUS | 483 | 0 | 483 |
| arbiter | GREEN_APPLE | 64 | 64 | 0 |
| arbiter | RED_APPLE | 60 | 60 | 0 |
| planner_v6 | ALOE | 147 | 0 | 0 |
| planner_v6 | CACTUS | 15428 | 0 | 15428 |
| planner_v6 | GREEN_APPLE | 97 | 97 | 0 |
| planner_v6 | RED_APPLE | 100 | 100 | 0 |

## Analysis

Reading rule of the recipe:

- cognitive cycles lived: not decided.
- food per 1000 cycles: supported.
**What the result says.** The v6 planner kept up with the world: no trial was late. In this condition v6 ate more food per
1000 cycles than the arbiter (0.99 against 0.69). The difference in life is +545 cycles (+10%), but its interval includes zero, so this
run does not show that v6 lives longer. All 60 creatures died of hunger, and the share of life at high hunger is the same in the two arms.

**What was seen after the results (not in the recipe, not tested).** v6 decides to EAT cactus very often. Cactus never lowers hunger and
raises pain. Death comes only from hunger or sleep, so this costs cycles and not life directly. A possible cause is that the plan value
or the model does not see the cost of this action. This has not been checked.

**Limits.** One density, one creature per trial, nodes c7, c8 and c10 only. The planner does not learn; the arbiter learns during its
life. The result does not hold for slower nodes, where the planner is late.
