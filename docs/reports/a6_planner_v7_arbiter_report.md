# Planner v7 against the arbiter, with the simplest creature

## Purpose

Compare the v7 planner creature with the arbiter creature, both with hunger, sleep and pain only and no OBSERVE (recipe: docs/experiments/a6_scene_v7_recipe.md, epic #139).

## Assumptions

The planner settings and the value are untuned and the planner does not learn: v7 was trained before the test on collection trials, while the arbiter starts each life empty. One creature per trial, mid density, cap 30,000 cycles, nodes c7, c8 and c10. Tedium was removed after a test result of v6, so these results do not compare with those of creatures with tedium.

## Hypothesis

v7 creatures live more cognitive cycles and eat more food per 1000 cycles than arbiter creatures of the same seed.

## Results

### Validity: decision delay

0 of 30 v7 trials have a 90th-percentile delay of 100 ms or more. The run can answer the question.
### Primary measures (all pairs)

![Primary measures (all pairs)](figures/a6_planner_v7_arbiter/primary.png)

| measure | arbiter mean | planner v7 mean | mean difference (v7 - arbiter) | 95% interval | pairs | hypothesis |
|---|---|---|---|---|---|---|
| cognitive cycles lived | 5345.000 | 6030.333 | 685.333 | [91.333, 1270.033] | 30 | supported |
| food per 1000 cycles | 0.636 | 1.095 | 0.459 | [0.154, 0.761] | 30 | supported |
### Secondary measures (descriptive)

![Secondary measures (descriptive)](figures/a6_planner_v7_arbiter/secondary.png)

| measure | arbiter mean | planner v7 mean | mean difference (v7 - arbiter) | 95% interval | pairs |
|---|---|---|---|---|---|
| share of life time at hunger >= 4 | 0.425 | 0.389 | -0.036 | [-0.074, 0.001] | 30 |
| SLEEP share of decisions | 0.200 | 0.185 | -0.015 | [-0.035, 0.006] | 30 |
| cactus share of EAT decisions | 0.492 | 0.957 | 0.466 | [0.378, 0.547] | 30 |
### Cause of death

| arm | hunger | sleep | cap | unknown |
|---|---|---|---|---|
| arbiter | 30 | 0 | 0 | 0 |
| planner_v7 | 30 | 0 | 0 | 0 |
### Trials

| seed | arm | node | median fresh plan (ms) | median delay (ms) | 90th percentile delay (ms) | processed share | cycles | cause of death |
|---|---|---|---|---|---|---|---|---|
| 20900 | arbiter | c10 |  | 0 | 1 | 1.00 | 4461 | hunger |
| 20900 | planner_v7 | c7 | 30 | 1 | 32 | 1.00 | 6201 | hunger |
| 20901 | arbiter | c7 |  | 0 | 1 | 1.00 | 5261 | hunger |
| 20901 | planner_v7 | c7 | 30 | 1 | 33 | 1.00 | 9921 | hunger |
| 20902 | arbiter | c7 |  | 0 | 1 | 1.00 | 4461 | hunger |
| 20902 | planner_v7 | c8 | 30 | 1 | 33 | 1.00 | 6541 | hunger |
| 20903 | arbiter | c7 |  | 0 | 1 | 1.00 | 4721 | hunger |
| 20903 | planner_v7 | c8 | 29 | 1 | 31 | 1.00 | 5861 | hunger |
| 20904 | arbiter | c7 |  | 0 | 1 | 1.00 | 5061 | hunger |
| 20904 | planner_v7 | c7 | 31 | 1 | 36 | 1.00 | 6341 | hunger |
| 20905 | arbiter | c8 |  | 0 | 1 | 1.00 | 5061 | hunger |
| 20905 | planner_v7 | c10 | 44 | 1 | 53 | 1.00 | 4921 | hunger |
| 20906 | arbiter | c8 |  | 0 | 1 | 1.00 | 4461 | hunger |
| 20906 | planner_v7 | c8 | 31 | 1 | 34 | 1.00 | 5521 | hunger |
| 20907 | arbiter | c8 |  | 0 | 1 | 1.00 | 4721 | hunger |
| 20907 | planner_v7 | c8 | 30 | 1 | 32 | 1.00 | 5321 | hunger |
| 20908 | arbiter | c8 |  | 0 | 1 | 1.00 | 4721 | hunger |
| 20908 | planner_v7 | c7 | 32 | 1 | 41 | 1.00 | 6001 | hunger |
| 20909 | arbiter | c8 |  | 0 | 1 | 1.00 | 6341 | hunger |
| 20909 | planner_v7 | c8 | 30 | 1 | 32 | 1.00 | 5461 | hunger |
| 20910 | arbiter | c7 |  | 0 | 1 | 1.00 | 5801 | hunger |
| 20910 | planner_v7 | c8 | 29 | 1 | 30 | 1.00 | 5761 | hunger |
| 20911 | arbiter | c7 |  | 0 | 1 | 1.00 | 4461 | hunger |
| 20911 | planner_v7 | c10 | 36 | 1 | 46 | 1.00 | 6701 | hunger |
| 20912 | arbiter | c8 |  | 0 | 1 | 1.00 | 5061 | hunger |
| 20912 | planner_v7 | c7 | 31 | 1 | 35 | 1.00 | 5741 | hunger |
| 20913 | arbiter | c10 |  | 0 | 1 | 1.00 | 5521 | hunger |
| 20913 | planner_v7 | c7 | 31 | 1 | 35 | 1.00 | 5061 | hunger |
| 20914 | arbiter | c8 |  | 0 | 1 | 1.00 | 4461 | hunger |
| 20914 | planner_v7 | c7 | 42 | 1 | 49 | 1.00 | 5661 | hunger |
| 20915 | arbiter | c7 |  | 0 | 1 | 1.00 | 5261 | hunger |
| 20915 | planner_v7 | c8 | 29 | 1 | 31 | 1.00 | 5941 | hunger |
| 20916 | arbiter | c8 |  | 0 | 1 | 1.00 | 4581 | hunger |
| 20916 | planner_v7 | c8 | 30 | 1 | 32 | 1.00 | 6461 | hunger |
| 20917 | arbiter | c7 |  | 0 | 1 | 1.00 | 6741 | hunger |
| 20917 | planner_v7 | c8 | 31 | 1 | 35 | 1.00 | 4441 | hunger |
| 20918 | arbiter | c7 |  | 0 | 1 | 1.00 | 4461 | hunger |
| 20918 | planner_v7 | c7 | 32 | 1 | 36 | 1.00 | 6341 | hunger |
| 20919 | arbiter | c8 |  | 0 | 1 | 1.00 | 6941 | hunger |
| 20919 | planner_v7 | c8 | 31 | 1 | 35 | 1.00 | 4781 | hunger |
| 20920 | arbiter | c8 |  | 0 | 1 | 1.00 | 5061 | hunger |
| 20920 | planner_v7 | c7 | 31 | 1 | 34 | 1.00 | 4921 | hunger |
| 20921 | arbiter | c7 |  | 0 | 1 | 1.00 | 5741 | hunger |
| 20921 | planner_v7 | c7 | 30 | 1 | 32 | 1.00 | 6181 | hunger |
| 20922 | arbiter | c8 |  | 0 | 1 | 1.00 | 5121 | hunger |
| 20922 | planner_v7 | c10 | 30 | 1 | 32 | 1.00 | 8081 | hunger |
| 20923 | arbiter | c7 |  | 0 | 1 | 1.00 | 5061 | hunger |
| 20923 | planner_v7 | c7 | 43 | 1 | 56 | 1.00 | 4581 | hunger |
| 20924 | arbiter | c10 |  | 0 | 1 | 1.00 | 7221 | hunger |
| 20924 | planner_v7 | c8 | 31 | 1 | 34 | 0.99 | 5741 | hunger |
| 20925 | arbiter | c8 |  | 0 | 1 | 1.00 | 5061 | hunger |
| 20925 | planner_v7 | c8 | 30 | 1 | 32 | 1.00 | 6141 | hunger |
| 20926 | arbiter | c7 |  | 0 | 1 | 1.00 | 4981 | hunger |
| 20926 | planner_v7 | c8 | 30 | 1 | 31 | 1.00 | 8901 | hunger |
| 20927 | arbiter | c7 |  | 0 | 1 | 1.00 | 9441 | hunger |
| 20927 | planner_v7 | c8 | 31 | 1 | 33 | 1.00 | 6661 | hunger |
| 20928 | arbiter | c8 |  | 0 | 1 | 1.00 | 4581 | hunger |
| 20928 | planner_v7 | c7 | 29 | 1 | 30 | 1.00 | 5201 | hunger |
| 20929 | arbiter | c8 |  | 0 | 1 | 1.00 | 5521 | hunger |
| 20929 | planner_v7 | c7 | 40 | 1 | 42 | 1.00 | 5521 | hunger |
### EAT outcomes by object (descriptive)

| arm | object | EAT outcomes | lowered hunger | raised pain |
|---|---|---|---|---|
| arbiter | ALOE | 67 | 0 | 0 |
| arbiter | CACTUS | 505 | 0 | 505 |
| arbiter | GREEN_APPLE | 57 | 57 | 0 |
| arbiter | RED_APPLE | 60 | 60 | 0 |
| planner_v7 | ALOE | 108 | 0 | 0 |
| planner_v7 | CACTUS | 21845 | 0 | 21845 |
| planner_v7 | GREEN_APPLE | 95 | 95 | 0 |
| planner_v7 | RED_APPLE | 122 | 122 | 0 |
### Other tests of the primary measures (added after the results were seen)

| measure | better / worse / equal pairs | Wilcoxon p | paired t p | sign-flip p | effect size (paired) | correlation of the arms |
|---|---|---|---|---|---|---|
| cognitive cycles lived | 19 / 10 / 1 | 0.035 | 0.034 | 0.033 | 0.41 | -0.10 |
| food per 1000 cycles | 20 / 9 / 1 | 0.008 | 0.007 | 0.007 | 0.53 | -0.21 |

The rule of the recipe is the bootstrap interval above; these tests were not planned. There are two primary measures and the recipe has
no correction for that. Food stays below 0.05 with Bonferroni or Holm. Cycles lived passes with Holm but not with Bonferroni (its p-value
times 2 is above 0.05), so it is moderate evidence. The arms of one seed are not positively correlated, so the pairing does not reduce
the noise.

## Analysis

Reading rule of the recipe:

- cognitive cycles lived: supported.
- food per 1000 cycles: supported.
**What the result says.** With the simplest creature, the v7 planner creature lived longer than the arbiter creature of the same
seed (+685 cognitive cycles, +13% of the arbiter mean) and ate more food per 1000 cycles (1.10 against 0.64). No planner trial was
late. All 60 creatures died of hunger.

**What was seen after the results (not in the recipe, not tested).** The planner still decides to EAT cactus very often: cactus is 96%
of its EAT decisions (arbiter: 49%), and all 21,845 cactus EAT outcomes raised pain and none lowered hunger. The offline gate (G1)
found no predicted fall of hunger after such an EAT in the collection data (states reached by the arbiter). The states that the planner
creatures reached were not checked, so an error of the model there is still possible. The cause was not studied.

**Limits.** One world and density, one creature per trial, nodes c7, c8 and c10. v7 was trained on collection trials before the test,
while the arbiter starts each life empty, so this is not a comparison of learning speed. Tedium and OBSERVE were removed after a test
result of v6.
