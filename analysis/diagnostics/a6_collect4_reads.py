"""Descriptive reads of the a6_collect4 data, with a6_collect2 for comparison (docs/experiments/a6_scene_v7_recipe.md, section 2).
Trials 1-7 only: trial 8 stays closed. Run: python3 -m analysis.diagnostics.a6_collect4_reads"""
import duckdb
q=lambda s: print(duckdb.sql(s).df().to_string(index=False))
for root in ["ml/data_a6_collect4","ml/data_a6_collect2"]:
    print("=====",root,"(trials 1-7)")
    g=f"'{root}/*/trial_[1-7]/"
    s=f"read_parquet({g}decision_steps.parquet', union_by_name=true)"
    q(f"select count(*) as rows, min(h_tedium) tedium_min, max(h_tedium) tedium_max, count(*) filter (where action='OBSERVE') observe_rows, max(h_hunger) hunger_max from {s}")
    q(f"select condition, case when h_hunger<2 then 'a <2' when h_hunger<4 then 'b 2-4' when h_hunger<6 then 'c 4-6' else 'd >=6' end as hunger, count(*) as rows from {s} group by 1,2 order by 1,2")
    q(f"select object_type, action, count(*) as rows from {s} group by 1,2 order by 1,2")
    q(f"select condition, count(*) creatures, sum(died::int) died, round(median(observed_s)) median_s from read_parquet({g}creatures.parquet') group by 1 order by 1")
