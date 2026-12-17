"""Issue #141 debugging checks (docs/plans/issue-141-vision-detection.md) on a trial with the perception_queries log.
Descriptive only, not an experiment analysis.

  1. detector coverage: of the objects whose body overlaps the cone (eye open at send) / the smell disk, the share the
     detector reported, and reports outside those sets;
  2. SEEING retention: share of (creature, cycle, object) SEEING entries of cycle t seen again at t+1;
  3. lag: for the ids reported by the query sent at decision cycle c, the share that are SEEING entries at cycle c+k.

Run: python3 analysis/diagnostics/issue141_perception_checks.py --base ml/data_issue141_after/standard/trial_1
"""
import argparse

import duckdb

LAGS = range(0, 5)


def coverage(con):
    return con.sql("""
        with q as (
          select eye_open,
                 list_filter(string_split(reported_seen, ','), lambda x: x <> '') seen,
                 list_filter(string_split(body_in_cone, ','), lambda x: x <> '') cone,
                 list_filter(string_split(reported_smelt, ','), lambda x: x <> '') smelt,
                 list_filter(string_split(body_in_smell_disk, ','), lambda x: x <> '') disk
          from pq)
        select count(*) queries,
               sum(eye_open::int) eye_open_queries,
               sum(case when eye_open then len(cone) end) in_cone,
               sum(case when eye_open then len(list_intersect(seen, cone)) end) in_cone_reported,
               sum(case when eye_open then len(seen) - len(list_intersect(seen, cone)) end) seen_outside_cone,
               sum(len(disk)) in_disk,
               sum(len(list_intersect(smelt, disk))) in_disk_reported,
               sum(len(smelt) - len(list_intersect(smelt, disk))) smelt_outside_disk
        from q""").fetchall()[0]


def retention(con):
    return con.sql("""
        with s as (select distinct creature_key, cycle, object_key, object_sequential from dp where sense = 'SEEING'),
             cycles as (select distinct creature_key, cycle from dp)
        select count(*) seeing_with_next_cycle,
               avg((n.cycle is not null)::int) seen_again
        from s join cycles c on c.creature_key = s.creature_key and c.cycle = s.cycle + 1
        left join s n on n.creature_key = s.creature_key and n.cycle = s.cycle + 1
                     and n.object_key = s.object_key and n.object_sequential = s.object_sequential""").fetchall()[0]


def lag_profile(con):
    rows = []
    for lag in LAGS:
        rows.append((lag,) + con.sql(f"""
            with r as (select creature_key, decision_cycle, unnest(list_filter(string_split(reported_seen, ','), lambda x: x <> '')) obj
                       from pq where eye_open),
                 s as (select distinct creature_key, cycle, object_key || ':' || object_sequential obj from dp where sense = 'SEEING'),
                 cycles as (select distinct creature_key, cycle from dp)
            select count(*), avg((s.obj is not null)::int)
            from r join cycles c on c.creature_key = r.creature_key and c.cycle = r.decision_cycle + {lag}
            left join s on s.creature_key = r.creature_key and s.cycle = r.decision_cycle + {lag} and s.obj = r.obj
            """).fetchall()[0])
    return rows


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", required=True, help="a trial directory holding perception_queries/decision_percepts parquet")
    args = parser.parse_args()
    con = duckdb.connect()
    con.sql(f"create view pq as select * from '{args.base}/perception_queries.parquet'")
    con.sql(f"create view dp as select * from '{args.base}/decision_percepts.parquet'")

    queries, eye_open, in_cone, in_cone_reported, seen_outside, in_disk, in_disk_reported, smelt_outside = coverage(con)
    print(f"queries {queries}, eye open {eye_open}")
    print(f"vision: {in_cone_reported}/{in_cone} in-cone objects reported = {in_cone_reported / max(in_cone, 1):.3f}; "
          f"reported outside the cone: {seen_outside}")
    print(f"smell: {in_disk_reported}/{in_disk} in-disk objects reported = {in_disk_reported / max(in_disk, 1):.3f}; "
          f"reported outside the disk: {smelt_outside}")
    with_next, seen_again = retention(con)
    print(f"SEEING retention t -> t+1: {seen_again:.3f} of {with_next} entries with a next cycle on record")
    print("lag k: share of ids reported by the query sent at cycle c that are SEEING entries at cycle c+k")
    for lag, count, share in lag_profile(con):
        print(f"  k={lag}: {share:.3f} of {count}")


if __name__ == "__main__":
    main()
