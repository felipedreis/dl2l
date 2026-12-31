"""Reading of the single-creature planner experiment (docs/experiments/a6_planner_single_recipe.md, section 4). Descriptive; paired by seed, 95% intervals
from 5,000 resamples of the 20 seeds. Run: python3 -m analysis.diagnostics.a6_planner_single_checks [--root ml/data_a6_planner_single] [--json out.json]"""
import argparse
import glob
import json

import duckdb
import numpy as np

ARMS = ("arbiter", "planner_v5", "planner_v6")
RESAMPLES = 5000
RNG_SEED = 0


def per_trial(connection, root, arm):
    """One row per trial (= one seed = one creature): the quantities of section 4 of the recipe.

    Life is counted in cognitive cycles (rows of behavioural_efficiency), not in decisions: a planner slower than the tick leaves a queue
    of decisions that are never processed before death. Food is an EAT outcome that lowered hunger; hunger >= 4 is a share of the time of
    life (the drives table), not of the decisions. sleep_share and cactus_share are shares of the processed decisions."""
    trials = {}
    for path in sorted(glob.glob(f"{root}/{arm}/trial_*")):
        read = {name: f"read_parquet('{path}/{name}.parquet')" for name in ("decision_steps", "behavioural_efficiency", "drive_outcomes", "drives", "creatures")}
        one = lambda query: connection.sql(query).fetchall()[0]
        trial, decisions, sleep_share, eats, cactus_eats = one(f"""select any_value(trial), count(*), avg((action = 'SLEEP')::int),
            sum((action = 'EAT')::int), sum((action = 'EAT' and object_type = 'CACTUS')::int) from {read['decision_steps']}""")
        cycles = one(f"select count(*) from {read['behavioural_efficiency']}")[0]
        food = one(f"select count(*) from {read['drive_outcomes']} where action = 'EAT' and d_hunger < 0")[0]
        hunger4 = one(f"""select sum(span * (final_hunger >= 4)::int) / sum(span)
            from (select final_hunger, lead(time) over (order by time) - time as span from {read['drives']})""")[0]
        lifetime_s = one(f"select lifetime_s from {read['creatures']}")[0]
        trials[trial] = dict(lived=cycles, lifetime_s=lifetime_s, decisions=decisions, processed_share=decisions / cycles,
                             food_per_1000=1000.0 * food / cycles, cactus_share=(cactus_eats / eats if eats else float("nan")),
                             hunger4=hunger4, sleep_share=sleep_share)
    return trials


def planner_stats(connection, root, arm):
    plans = glob.glob(f"{root}/{arm}/trial_*/planner_values.parquet")
    if not plans:
        return {}
    listing = repr(sorted(plans))
    fresh, kept = connection.sql(f"""select avg(plan_ms) filter (where not cached), avg(cached::int) from read_parquet({listing}, union_by_name=true) where chosen""").fetchall()[0]
    reasons = connection.sql(f"""select reason, count(*) from read_parquet({listing}, union_by_name=true) where chosen group by 1 order by 2 desc""").fetchall()
    return {"fresh_plan_ms": fresh, "kept_share": kept, "reasons": reasons}


def paired(first, second, key, rng):
    trials = sorted(set(first) & set(second))
    diffs = np.array([second[t][key] - first[t][key] for t in trials], dtype=float)
    diffs = diffs[~np.isnan(diffs)]
    means = [rng.choice(diffs, len(diffs), replace=True).mean() for _ in range(RESAMPLES)]
    return float(diffs.mean()), float(np.percentile(means, 2.5)), float(np.percentile(means, 97.5)), len(diffs)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", default="ml/data_a6_planner_single")
    parser.add_argument("--json", default=None)
    args = parser.parse_args()
    connection = duckdb.connect()
    data = {arm: per_trial(connection, args.root, arm) for arm in ARMS}
    out = {"arms": {}, "paired": {}}
    for arm in ARMS:
        lives = sorted(row["lived"] for row in data[arm].values())
        summary = {"trials": len(lives), "lived_median": lives[len(lives) // 2], "lived_min": lives[0], "lived_max": lives[-1],
                   "reached_cap": sum(1 for value in lives if value >= 30000)}
        for key in ("lifetime_s", "processed_share", "food_per_1000", "cactus_share", "hunger4", "sleep_share"):
            values = np.array([row[key] for row in data[arm].values()], dtype=float)
            summary[key] = float(np.nanmean(values))
        summary.update(planner_stats(connection, args.root, arm))
        out["arms"][arm] = summary
        print(arm, json.dumps(summary, default=float))
    rng = np.random.default_rng(RNG_SEED)
    for first, second in (("arbiter", "planner_v5"), ("arbiter", "planner_v6"), ("planner_v5", "planner_v6")):
        for key in ("lived", "lifetime_s", "food_per_1000", "cactus_share", "hunger4", "sleep_share"):
            mean, low, high, count = paired(data[first], data[second], key, rng)
            out["paired"][f"{second} - {first}: {key}"] = [mean, low, high, count]
            print(f"{second} - {first}  {key:14s} mean {mean:10.4f}  95% [{low:10.4f}, {high:10.4f}]  n={count}")
    if args.json:
        json.dump(out, open(args.json, "w"), indent=1, default=float)


if __name__ == "__main__":
    main()
