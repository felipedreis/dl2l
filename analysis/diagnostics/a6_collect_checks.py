"""Checks D1-D5 of docs/experiments/a6_collect_recipe.md on ml/data_a6_collect.
Trial N has seed 20000 + N - 1: train = trials 1-6, validation = trial 7, offline test = trial 8 (split by whole seed, every density)."""
import duckdb

ROOT = "ml/data_a6_collect/*/trial_*"
TABLES = ["decision_steps", "cycle_outcomes", "decision_percepts", "drive_outcomes", "arbitration_decisions", "creatures"]
c = duckdb.connect()
for t in TABLES:
    c.execute(f"CREATE VIEW {t} AS SELECT * FROM read_parquet('{ROOT}/{t}.parquet', union_by_name=true)")
c.execute("CREATE VIEW train_steps AS SELECT * FROM decision_steps WHERE trial <= 6")


def q(title, sql):
    print(f"\n## {title}")
    print(c.execute(sql).df().to_string(index=False))


q("D1 trials present and rows per table (min over trials)", """
  SELECT 'decision_steps' t, count(DISTINCT condition||trial) trials, min(n) min_rows FROM (SELECT condition, trial, count(*) n FROM decision_steps GROUP BY ALL)
  UNION ALL SELECT 'cycle_outcomes', count(DISTINCT condition||trial), min(n) FROM (SELECT condition, trial, count(*) n FROM cycle_outcomes GROUP BY ALL)
  UNION ALL SELECT 'decision_percepts', count(DISTINCT condition||trial), min(n) FROM (SELECT condition, trial, count(*) n FROM decision_percepts GROUP BY ALL)""")
q("D1 decision_steps = arbitration_decisions per creature", """
  SELECT count(*) creatures, sum(CASE WHEN d.n = a.n THEN 1 ELSE 0 END) equal FROM
  (SELECT condition, trial, creature_key, count(*) n FROM decision_steps GROUP BY ALL) d
  JOIN (SELECT condition, trial, creature_key, count(*) n FROM arbitration_decisions GROUP BY ALL) a USING (condition, trial, creature_key)""")
q("D2 share of TRAIN-seed decisions at hunger >= 4 / >= 6, per density and pooled", """
  SELECT coalesce(condition, 'POOLED') density, count(*) decisions, round(100*avg(CASE WHEN h_hunger >= 4 THEN 1 ELSE 0 END),2) pct_h4,
         round(100*avg(CASE WHEN h_hunger >= 6 THEN 1 ELSE 0 END),2) pct_h6, sum(CASE WHEN h_hunger >= 4 THEN 1 ELSE 0 END) rows_h4,
         sum(CASE WHEN h_hunger >= 6 THEN 1 ELSE 0 END) rows_h6
  FROM train_steps GROUP BY ROLLUP(condition) ORDER BY 1""")
q("D3 train-seed rows per (object type, action): pairs below 10 000", """
  SELECT object_type, action, count(*) n FROM train_steps GROUP BY ALL HAVING count(*) < 10000 ORDER BY n""")
q("D3 train-seed rows per (object type, action): all pairs", """
  PIVOT (SELECT object_type, action FROM train_steps) ON action USING count(*) GROUP BY object_type ORDER BY object_type""")
q("D4 creatures, deaths and observed time per density", """
  SELECT condition density, count(*) creatures, sum(CASE WHEN died THEN 1 ELSE 0 END) died, round(avg(observed_s)/60,1) mean_obs_min,
         round(quantile_cont(observed_s,0.5)/60,1) median_obs_min, round(max(observed_s)/60,1) max_obs_min
  FROM creatures GROUP BY condition ORDER BY 1""")
q("D4 creature-hours and decisions per density (all seeds)", """
  SELECT c.condition density, round(sum(observed_s)/3600,1) creature_hours, (SELECT count(*) FROM decision_steps d WHERE d.condition=c.condition) decisions
  FROM creatures c GROUP BY c.condition ORDER BY 1""")
q("D5 conservation per creature, dead vs survivors (rows cycle_outcomes - non-baseline drive_outcomes)", """
  SELECT cr.died, count(*) creatures, round(avg(o.n - d.n),1) mean_row_diff, max(abs(o.n - d.n)) max_abs_diff
  FROM (SELECT condition, trial, creature_key, count(*) n FROM cycle_outcomes GROUP BY ALL) o
  JOIN (SELECT condition, trial, creature_key, count(*) n FROM drive_outcomes WHERE action <> 'BASELINE' GROUP BY ALL) d USING (condition, trial, creature_key)
  JOIN creatures cr USING (condition, trial, creature_key) GROUP BY cr.died""")
