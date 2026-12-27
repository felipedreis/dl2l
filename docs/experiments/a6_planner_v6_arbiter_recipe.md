# Recipe: planner v6 against the arbiter, without a decision delay

Epic #139 · Written 2026-12-27, before the run · **Approved by the researcher 2026-12-27** · Spec `experiments/a6_planner_v6_arbiter.yml` · Data `ml/data_a6_planner_v6_arbiter`, HF `a6_planner_v6_arbiter/` · Image `sha-09e260d` for both arms.

## Purpose
Compare the v6 planner creature with the arbiter creature when the planner keeps up with the world. In `a6_planner_single` and `a6_planner_speed` many planner creatures acted on old scenes.

## Where the hypothesis comes from
An analysis made after seeing `a6_planner_speed` (not in its recipe): the 8 v6 creatures without a delay (all on node c10) lived 2012 cycles more than the arbiter of the same seed and ate 1.50 against 0.55 foods per 1000 cycles; the 12 with a delay (c1, c2) lived 508 cycles less and ate 0.15. It is exploratory: small groups, nodes not assigned at random, arbiter from an earlier run. This run tests it on new seeds.

## Hypothesis
On fast nodes, v6 creatures live more cognitive cycles and eat more food per 1000 cycles than arbiter creatures of the same seed.

## Design
- Two arms, confs unchanged: `a6_single_arbiter.conf` (exploration 0.03), `a6_single_planner_v6.conf`. One creature per trial, mid density, cap 30,000 cycles. v5 is not run.
- The arbiter is run again, in the same job, with the same image and nodes.
- **30 new seeds, 20700-20729.** From the 8 pairs without delay (paired effect size 1.1 for cycles, 1.3 for food), 9 pairs give 80% power for the observed effect and 27 for half of it.
- **Nodes c7, c8 and c10 only** (`-e ccad_sim_exclude_nodes=c1,c2,c3,c4,c5,c6,c9,c11`). c1, c2 and c6 were slow; the others were not measured.

## Assumptions
The planner settings and the value are untuned and the planner does not learn. The arbiter learns during its life. One density.

## Read
Per creature, paired by seed, mean difference with a 95% bootstrap interval (5,000 resamples).
- **Primary:** cognitive cycles lived (rows of `behavioural_efficiency`); food (EAT outcomes that lowered hunger) per 1000 cycles.
- **Secondary (descriptive):** share of life time at hunger >= 4, SLEEP share, cactus share of EAT decisions, cause of death.
- **Validity, per trial:** node, median fresh-plan time, decision delay (time of the decision minus time of its cognitive cycle), share of cycles whose decision was processed.

**Reading rule.** The hypothesis is supported for a primary measure when its interval is above zero, rejected when below zero, and otherwise not decided. All 30 pairs are analysed. If a v6 trial has a 90th-percentile delay of 100 ms or more it stays in; the number of such trials is reported and the result is also shown without them. With more than 6 such trials (20%) the run does not answer the question.
