"""Checks L1-L4 of docs/experiments/a6_perception_log_recipe.md on a trial with the sense / executed-entry log. Descriptive only.
Run: python3 -m analysis.diagnostics.a6_perception_log_checks [--base ml/data_a6_perception_log_pilot/standard/trial_1]"""
import argparse

import duckdb


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="ml/data_a6_perception_log_pilot/standard/trial_1")
    a = ap.parse_args()
    c = duckdb.connect()
    P, S = f"'{a.base}/decision_percepts.parquet'", f"'{a.base}/decision_steps.parquet'"
    q = lambda s: c.sql(s).fetchall()
    print("columns:", [x[0] for x in c.sql(f"select * from {P} limit 0").description] if False else c.sql(f"select * from {P} limit 0").columns, c.sql(f"select * from {S} limit 0").columns[-2:])

    print("\nL1 target_rank points at the entry of the executed object")
    print(q(f"""select count(*) decisions, sum((target_rank<0)::int) unknown_rank,
        sum((target_rank>=0 and p.object_key is distinct from st.target_key)::int) rank_points_elsewhere
        from {S} st left join {P} p on p.creature_key=st.creature_key and p.cycle=st.cycle and p.rank=st.target_rank"""))
    print("senses overall:", q(f"select coalesce(sense,'(none: self entry)') s, count(*) from {P} group by 1 order by 2 desc"))

    print("\nL2 objects with more than one entry in a cycle, by the senses of their entries")
    print(q(f"""with g as (select creature_key,cycle,object_key, string_agg(coalesce(sense,'-'), '+' order by sense) senses, count(*) n from {P} group by 1,2,3)
        select n, senses, count(*) c from g where n>1 group by 1,2 order by c desc limit 12"""))
    print("share of objects-in-a-cycle with more than one entry:", q(f"""with g as (select count(*) n from {P} group by creature_key,cycle,object_key) select round(avg((n>1)::int),3) from g"""))

    print("\nL3 successor of an (object, sense) entry in the next cycle: number of entries of the same object and sense")
    print(q(f"""with cur as (select creature_key,cycle,object_key,sense,count(*) n_now from {P} where object_key is not null group by 1,2,3,4),
        nxt as (select creature_key,cycle-1 cycle,object_key,sense,count(*) n_next from {P} where object_key is not null group by 1,2,3,4)
        select cur.sense, n_now, coalesce(n_next,0) n_next, count(*) c from cur left join nxt using (creature_key,cycle,object_key,sense)
        group by 1,2,3 order by 1,2,3"""))
    print("(entries whose next cycle is not on record are counted as 0 here; read with the 'n_now' column)")

    print("\nL4 touch entries")
    print(q(f"""select count(*) touch_entries, round(avg((distance=0 and angle=0)::int),3) share_dist0_angle0, round(avg(contact::int),3) share_contact from {P} where sense='TOUCHING'"""))
    print("objects with both a TOUCHING and a SEEING entry: SEEING entry's contact flag:", q(f"""with t as (select creature_key,cycle,object_key from {P} where sense='TOUCHING'),
        s as (select creature_key,cycle,object_key,bool_or(contact) seeing_contact, min(distance) seeing_dist from {P} where sense='SEEING' group by 1,2,3)
        select count(*) n, round(avg(seeing_contact::int),3) seeing_says_contact, round(median(seeing_dist),2) median_seeing_distance from t join s using (creature_key,cycle,object_key)"""))


if __name__ == "__main__":
    main()
