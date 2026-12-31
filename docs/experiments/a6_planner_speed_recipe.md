# Recipe: planning time in a real simulation after the v6 speed-up

Epic #139 · Written 2026-12-25, before the run · Spec `experiments/a6_planner_speed.yml` · Data `ml/data_a6_planner_speed`, HF `a6_planner_speed/` · Image `sha-09e260d`.

**Question.** How long does a fresh plan take inside a running simulation on CCAD with the v6 history encoded once per scene?

**Design.** The `planner_v5` and `planner_v6` arms of `a6_planner_single`, unchanged confs, seeds 20600-20619 (all 20: the earlier per-trial means range from 23 to 1,125 ms, so a few seeds would mostly measure the node a trial landed on), one creature per trial. The earlier values are read from the same seeds of `ml/data_a6_planner_single`. v5 runs the same model file as before, so it shows how much the two runs differ for reasons other than the change (node, load).

**Read** (descriptive, per trial): mean and median time of fresh plans (`planner_values.plan_ms`, chosen row, not cached), share of decisions that reused a kept plan, mean plan time per decision, share of fresh plans over 33 ms.

**Not read here:** behaviour or survival. No claim is made about them.
