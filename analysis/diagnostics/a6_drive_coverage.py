"""Rows and creatures per hunger x tedium cell of the scene-model training data (docs/experiments/a6_collect3_recipe.md, section 4).
A row is a decision whose next cycle also has a decision (what the trainer reads).
Run: python3 -m analysis.diagnostics.a6_drive_coverage "<glob of trial dirs>" ["<glob>" ...]"""
import glob
import sys

import duckdb

EDGES = (2, 4, 6)
LABELS = ("<2", "2-4", "4-6", ">=6")


def cell(column):
    return " + ".join(f"({column} >= {edge})::int" for edge in EDGES)


def trial_cells(path):
    """(hunger cell, tedium cell) -> (rows, creatures) of one trial."""
    query = f"""with steps as (select creature_key, cycle, h_hunger, h_tedium,
            lead(cycle) over (partition by creature_key order by cycle) as next_cycle from read_parquet('{path}/decision_steps.parquet'))
        select {cell('h_hunger')}, {cell('h_tedium')}, count(*), count(distinct creature_key) from steps where next_cycle = cycle + 1 group by 1, 2"""
    return {(hunger, tedium): (rows, creatures) for hunger, tedium, rows, creatures in duckdb.sql(query).fetchall()}


def coverage(pattern):
    """Sums over the trials of a glob; a creature of one trial is a different creature from one of another."""
    totals, trials = {}, sorted(glob.glob(pattern))
    for path in trials:
        for key, (rows, creatures) in trial_cells(path).items():
            previous = totals.get(key, (0, 0))
            totals[key] = (previous[0] + rows, previous[1] + creatures)
    return totals, len(trials)


def show(title, totals, index):
    print(f"{title}\n  hunger \\ tedium " + "".join(f"{label:>10}" for label in LABELS))
    for hunger, label in enumerate(LABELS):
        print(f"  {label:>15} " + "".join(f"{totals.get((hunger, tedium), (0, 0))[index]:>10}" for tedium in range(len(LABELS))))


def main():
    for pattern in sys.argv[1:]:
        totals, trials = coverage(pattern)
        print(f"== {pattern}: {trials} trials, {sum(rows for rows, _ in totals.values())} rows")
        show("rows", totals, 0)
        show("creatures", totals, 1)


if __name__ == "__main__":
    main()
