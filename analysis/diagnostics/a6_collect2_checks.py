"""Checks D1-D5 of docs/experiments/a6_collect2_recipe.md (the re-collection after the vision fix). Descriptive only; no pass/fail.
Run: python3 -m analysis.diagnostics.a6_collect2_checks [--root ml/data_a6_collect2] [--old ml/data_a6_collect]"""
import argparse
import glob

import duckdb

DENSITIES = ("dense", "mid", "sparse")
TABLES = ("decision_steps", "decision_percepts", "arbitration_decisions", "perception_queries")


def files(root, table, densities=DENSITIES, trials=None):
    out = []
    for density in densities:
        for path in sorted(glob.glob(f"{root}/{density}/trial_*/{table}.parquet")):
            trial = int(path.split("trial_")[-1].split("/")[0])
            if trials is None or trial in trials:
                out.append(path)
    return out


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", default="ml/data_a6_collect2")
    parser.add_argument("--old", default="ml/data_a6_collect")
    args = parser.parse_args()
    con = duckdb.connect()
    query = lambda sql: con.sql(sql).fetchall()
    steps = repr(files(args.root, "decision_steps"))
    percepts = repr(files(args.root, "decision_percepts"))
    queries = repr(files(args.root, "perception_queries"))

    print("D1 tables and columns")
    for table in TABLES:
        found = len(files(args.root, table))
        print(f"  {table}: {found} of 24 trials")
    print("  decision_steps vs arbitration_decisions rows per trial (equal?):", query(f"""
        select count(*) trials, sum((s.n = a.n)::int) equal from
        (select condition, trial, count(*) n from read_parquet({steps}, union_by_name=true) group by 1,2) s
        join (select condition, trial, count(*) n from read_parquet({repr(files(args.root, 'arbitration_decisions'))}, union_by_name=true) group by 1,2) a using (condition, trial)"""))
    print("  target_rank unknown (-1) / pointing at another object:", query(f"""
        select sum((st.target_rank < 0)::int), sum((st.target_rank >= 0 and p.object_key is distinct from st.target_key)::int), count(*)
        from read_parquet({steps}, union_by_name=true) st
        left join read_parquet({percepts}, union_by_name=true) p
          on p.creature_key = st.creature_key and p.cycle = st.cycle and p.rank = st.target_rank and p.condition = st.condition and p.trial = st.trial"""))

    print("\nD2 perception: the detector against the analytic cone / smell disk (perception_queries)")
    ids = lambda column: f"list_filter(string_split({column}, ','), lambda piece: piece <> '')"
    print("  queries:", query(f"select count(*) from read_parquet({queries}, union_by_name=true)"))
    print("  in-cone objects reported (share):", query(f"""
        select sum(len(list_intersect({ids('body_in_cone')}, {ids('reported_seen')}))) reported, sum(len({ids('body_in_cone')})) in_cone
        from read_parquet({queries}, union_by_name=true) where eye_open"""))
    print("  in-smell-disk objects reported (share):", query(f"""
        select sum(len(list_intersect({ids('body_in_smell_disk')}, {ids('reported_smelt')}))) reported, sum(len({ids('body_in_smell_disk')})) in_disk
        from read_parquet({queries}, union_by_name=true)"""))
    print("  SEEING entries seen again by sight next cycle:", query(f"""
        with see as (select condition, trial, creature_key, cycle, object_key from read_parquet({percepts}, union_by_name=true) where sense = 'SEEING'),
        nxt as (select condition, trial, creature_key, cycle - 1 cycle, object_key from see),
        on_record as (select distinct condition, trial, creature_key, cycle - 1 cycle from read_parquet({percepts}, union_by_name=true))
        select count(*) entries, round(avg((n.object_key is not null)::int), 3) seen_again
        from see s join on_record r using (condition, trial, creature_key, cycle)
        left join nxt n using (condition, trial, creature_key, cycle, object_key)"""))

    print("\nD3 candidate-set entries")
    print("  entries by sense:", query(f"select coalesce(sense, '(self)') s, count(*) from read_parquet({percepts}, union_by_name=true) group by 1 order by 2 desc"))
    print("  objects with more than one entry in a cycle, by the senses:", query(f"""
        with g as (select condition, trial, creature_key, cycle, object_key, string_agg(coalesce(sense, '-'), '+' order by sense) senses, count(*) n
                   from read_parquet({percepts}, union_by_name=true) group by 1, 2, 3, 4, 5)
        select senses, count(*) from g where n > 1 group by 1 order by 2 desc limit 8"""))
    print("  share of (object, cycle) with more than one entry:", query(f"""
        with g as (select count(*) n from read_parquet({percepts}, union_by_name=true) group by condition, trial, creature_key, cycle, object_key)
        select round(avg((n > 1)::int), 4) from g"""))
    print("  successor of an (object, sense) entry next cycle: sense, entries now, with exactly one same-sense entry next, none, several:", query(f"""
        with cur as (select condition, trial, creature_key, cycle, object_key, sense, count(*) n_now from read_parquet({percepts}, union_by_name=true) where object_key is not null group by 1,2,3,4,5,6),
        nxt as (select condition, trial, creature_key, cycle - 1 cycle, object_key, sense, count(*) n_next from read_parquet({percepts}, union_by_name=true) where object_key is not null group by 1,2,3,4,5,6),
        on_record as (select distinct condition, trial, creature_key, cycle - 1 cycle from read_parquet({percepts}, union_by_name=true))
        select cur.sense, count(*) entries, sum((coalesce(n_next,0) = 1)::int) one, sum((coalesce(n_next,0) = 0)::int) none, sum((coalesce(n_next,0) > 1)::int) several
        from cur join on_record using (condition, trial, creature_key, cycle) left join nxt using (condition, trial, creature_key, cycle, object_key, sense)
        group by 1 order by 2 desc"""))

    print("\nD4 coverage (train seeds = trials 1-6) and lives")
    train = repr(files(args.root, "decision_steps", trials=range(1, 7)))
    print("  share of train decisions at hunger >= 4 / >= 6, by density:")
    for density in DENSITIES:
        sub = repr(files(args.root, "decision_steps", densities=(density,), trials=range(1, 7)))
        print(" ", density, query(f"select round(avg((h_hunger >= 4)::int), 3), round(avg((h_hunger >= 6)::int), 3), count(*) from read_parquet({sub}, union_by_name=true)"))
    print("  train decisions per (executed object type, action), smallest 5:", query(f"""
        select object_type, action, count(*) n from read_parquet({train}, union_by_name=true) where object_type is not null group by 1,2 order by n limit 5"""))
    for density in DENSITIES:
        sub = repr(files(args.root, "decision_steps", densities=(density,)))
        print(" ", density, "cycles per creature (mean, min, max):", query(f"select round(avg(m)), min(m), max(m) from (select creature_key, trial, max(cycle) m from read_parquet({sub}, union_by_name=true) group by 1, 2)"))

    print("\nD5 against the old a6_collect (all densities pooled)")
    for name, root in (("old", args.old), ("new", args.root)):
        sub = repr(files(root, "decision_steps"))
        total = query(f"select count(*) from read_parquet({sub}, union_by_name=true)")[0][0]
        acts = query(f"select action, round(100.0 * count(*) / {total}, 1) from read_parquet({sub}, union_by_name=true) group by 1 order by 2 desc")
        eaten = query(f"select object_type, round(100.0 * count(*) / (select count(*) from read_parquet({sub}, union_by_name=true) where action = 'EAT'), 1) from read_parquet({sub}, union_by_name=true) where action = 'EAT' group by 1 order by 2 desc")
        print(f"  {name}: decisions {total}; acts % {dict(acts)}; eaten objects % {dict(eaten)}")


if __name__ == "__main__":
    main()
