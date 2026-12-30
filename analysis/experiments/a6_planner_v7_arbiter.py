"""Planner v7 against the arbiter with the simplest creature (docs/experiments/a6_scene_v7_recipe.md, section 5, epic #139).

Written before the results. The measures, the validity checks and the reading rule are those of a6_planner_v6_arbiter_recipe.md.
Nodes come from <fig_dir>/nodes.txt (lines "condition trial node", taken from sacct), because the data has no node."""
import glob

import duckdb
import matplotlib.pyplot as plt
import numpy as np
from scipy import stats

from dl2l_analysis import figures, report

BASE, PLANNER = "arbiter", "planner_v7"
RESAMPLES = 5000
RNG_SEED = 0
CAP_CYCLES = 30000
LATE_P90_MS = 100
LATE_LIMIT_SHARE = 0.2
DEATH_DRIVE = 6.9  # death is at 7; the last drives row is written just before it

PRIMARY = (("lived", "cognitive cycles lived"), ("food_per_1000", "food per 1000 cycles"))
SECONDARY = (("hunger4", "share of life time at hunger >= 4"), ("sleep_share", "SLEEP share of decisions"),
             ("cactus_share", "cactus share of EAT decisions"))


def read_nodes(cfg):
    path = cfg.fig_dir / "nodes.txt"
    if not path.exists():
        return {}
    rows = (line.split() for line in path.read_text().splitlines() if line.strip())
    return {(condition, int(trial)): node for condition, trial, node in rows}


def table(path, name):
    return f"read_parquet('{path}/{name}.parquet')"


def one(query):
    return duckdb.sql(query).fetchall()[0]


def behaviour(path):
    cycles = one(f"select count(*) from {table(path, 'behavioural_efficiency')}")[0]
    decisions, sleep_share, eats, cactus = one(f"""select count(*), avg((action = 'SLEEP')::int), sum((action = 'EAT')::int),
        sum((action = 'EAT' and object_type = 'CACTUS')::int) from {table(path, 'decision_steps')}""")
    food = one(f"select count(*) from {table(path, 'drive_outcomes')} where action = 'EAT' and d_hunger < 0")[0]
    hunger4 = one(f"""select sum(span * (final_hunger >= 4)::int) / sum(span) from
        (select final_hunger, lead(time) over (order by time) - time as span from {table(path, 'drives')})""")[0]
    hunger, sleep = one(f"select final_hunger, final_sleep from {table(path, 'drives')} order by time desc limit 1")
    if hunger >= DEATH_DRIVE:
        cause = "hunger"
    elif sleep >= DEATH_DRIVE:
        cause = "sleep"
    else:
        cause = "cap" if cycles >= CAP_CYCLES else "unknown"
    return dict(lived=cycles, processed_share=decisions / cycles, food_per_1000=1000.0 * food / cycles, hunger4=hunger4,
                sleep_share=sleep_share, cactus_share=cactus / eats if eats else float("nan"), cause=cause)


def timing(path, condition):
    """Decision delay: the time of a decision minus the time of its cognitive cycle (the k-th behavioural_efficiency row)."""
    median_delay, p90_delay = one(f"""with cycles as (select row_number() over (order by time) as cycle, time
            from {table(path, 'behavioural_efficiency')})
        select median(decision.time_ms - cycles.time), quantile_cont(decision.time_ms - cycles.time, 0.9)
        from {table(path, 'arbitration_decisions')} as decision join cycles using (cycle)""")
    plan_ms = float("nan")
    if condition == PLANNER:
        plan_ms = one(f"select median(plan_ms) from {table(path, 'planner_values')} where chosen and not cached")[0]
    return dict(delay_median=median_delay, delay_p90=p90_delay, plan_ms=plan_ms)


def load(cfg):
    nodes = read_nodes(cfg)
    data = {}
    for condition in (BASE, PLANNER):
        rows = {}
        for path in glob.glob(f"{cfg.data_dir_for(condition)}/{condition}/trial_*"):
            trial = int(path.rsplit("_", 1)[1])
            seed = one(f"select seed from {table(path, 'run_info')}")[0]
            rows[seed] = dict(trial=trial, node=nodes.get((condition, trial), "?"), **behaviour(path), **timing(path, condition))
        data[condition] = rows
    seeds = sorted(set(data[BASE]) & set(data[PLANNER]))
    if len(seeds) != cfg.trials:
        raise RuntimeError(f"the recipe needs all {cfg.trials} pairs; found {len(seeds)}")
    return data, seeds


def paired(data, seeds, key):
    diffs = np.array([data[PLANNER][seed][key] - data[BASE][seed][key] for seed in seeds], dtype=float)
    diffs = diffs[~np.isnan(diffs)]
    rng = np.random.default_rng(RNG_SEED)
    means = rng.choice(diffs, (RESAMPLES, len(diffs)), replace=True).mean(axis=1)
    return float(diffs.mean()), float(np.percentile(means, 2.5)), float(np.percentile(means, 97.5)), len(diffs)


def verdict(low, high):
    if low > 0:
        return "supported"
    return "rejected" if high < 0 else "not decided"


def comparison_table(data, seeds, measures, with_verdict):
    head = "| measure | arbiter mean | planner v7 mean | mean difference (v7 - arbiter) | 95% interval | pairs |"
    lines = [head + (" hypothesis |" if with_verdict else ""), "|---" * (7 if with_verdict else 6) + "|"]
    for key, label in measures:
        mean, low, high, count = paired(data, seeds, key)
        arms = [np.nanmean([data[condition][seed][key] for seed in seeds]) for condition in (BASE, PLANNER)]
        row = f"| {label} | {arms[0]:.3f} | {arms[1]:.3f} | {mean:.3f} | [{low:.3f}, {high:.3f}] | {count} |"
        lines.append(row + (f" {verdict(low, high)} |" if with_verdict else ""))
    return "\n".join(lines)


def validity_table(data, seeds):
    lines = ["| seed | arm | node | median fresh plan (ms) | median delay (ms) | 90th percentile delay (ms) | processed share | cycles | cause of death |",
             "|---" * 9 + "|"]
    for seed in seeds:
        for condition in (BASE, PLANNER):
            row = data[condition][seed]
            plan = "" if np.isnan(row["plan_ms"]) else f"{row['plan_ms']:.0f}"
            lines.append(f"| {seed} | {condition} | {row['node']} | {plan} | {row['delay_median']:.0f} | {row['delay_p90']:.0f} | "
                         f"{row['processed_share']:.2f} | {row['lived']} | {row['cause']} |")
    return "\n".join(lines)


def cause_counts(data, seeds):
    lines = ["| arm | hunger | sleep | cap | unknown |", "|---" * 5 + "|"]
    for condition in (BASE, PLANNER):
        causes = [data[condition][seed]["cause"] for seed in seeds]
        lines.append(f"| {condition} | " + " | ".join(str(causes.count(name)) for name in ("hunger", "sleep", "cap", "unknown")) + " |")
    return "\n".join(lines)


def eat_outcomes(cfg):
    """What the EAT outcomes did, by arm and object (descriptive)."""
    lines = ["| arm | object | EAT outcomes | lowered hunger | raised pain |", "|---" * 5 + "|"]
    for condition in (BASE, PLANNER):
        files = f"read_parquet('{cfg.data_dir_for(condition)}/{condition}/trial_*/drive_outcomes.parquet', union_by_name=true)"
        rows = duckdb.sql(f"""select object_type, count(*), sum((d_hunger < 0)::int), sum((d_pain > 0)::int) from {files}
            where action = 'EAT' and object_type is not null group by 1 order by 1""").fetchall()
        lines += [f"| {condition} | {kind} | {count} | {fed} | {hurt} |" for kind, count, fed, hurt in rows]
    return "\n".join(lines)


def sensitivity_table(data, seeds):
    """Added after the results were seen: the primary measures with other paired tests."""
    lines = ["| measure | better / worse / equal pairs | Wilcoxon p | paired t p | sign-flip p | effect size (paired) | correlation of the arms |",
             "|---" * 7 + "|"]
    for key, label in PRIMARY:
        base, planner = (np.array([data[condition][seed][key] for seed in seeds], dtype=float) for condition in (BASE, PLANNER))
        diffs = planner - base
        signs = np.random.default_rng(RNG_SEED).choice([-1, 1], (200_000, len(diffs)))
        flip = np.mean(np.abs((signs * diffs).mean(axis=1)) >= abs(diffs.mean()) - 1e-12)
        lines.append(f"| {label} | {(diffs > 0).sum()} / {(diffs < 0).sum()} / {(diffs == 0).sum()} | {stats.wilcoxon(diffs).pvalue:.3f} | "
                     f"{stats.ttest_rel(planner, base).pvalue:.3f} | {flip:.3f} | {diffs.mean() / diffs.std(ddof=1):.2f} | "
                     f"{np.corrcoef(base, planner)[0, 1]:.2f} |")
    return "\n".join(lines) + """

The rule of the recipe is the bootstrap interval above; these tests were not planned. There are two primary measures and the recipe has
no correction for that. Food stays below 0.05 with Bonferroni or Holm. Cycles lived passes with Holm but not with Bonferroni (its p-value
times 2 is above 0.05), so it is moderate evidence. The arms of one seed are not positively correlated, so the pairing does not reduce
the noise."""


POST_HOC = """**What the result says.** With the simplest creature, the v7 planner creature lived longer than the arbiter creature of the same
seed (+685 cognitive cycles, +13% of the arbiter mean) and ate more food per 1000 cycles (1.10 against 0.64). No planner trial was
late. All 60 creatures died of hunger.

**What was seen after the results (not in the recipe, not tested).** The planner still decides to EAT cactus very often: cactus is 96%
of its EAT decisions (arbiter: 49%), and all 21,845 cactus EAT outcomes raised pain and none lowered hunger. The offline gate (G1)
found no predicted fall of hunger after such an EAT in the collection data (states reached by the arbiter). The states that the planner
creatures reached were not checked, so an error of the model there is still possible. The cause was not studied.

**Limits.** One world and density, one creature per trial, nodes c7, c8 and c10. v7 was trained on collection trials before the test,
while the arbiter starts each life empty, so this is not a comparison of learning speed. Tedium and OBSERVE were removed after a test
result of v6."""


def figure(cfg, data, seeds, measures, name):
    fig, axes = plt.subplots(1, len(measures), figsize=(5 * len(measures), 4))
    for axis, (key, label) in zip(axes, measures):
        values = [[data[condition][seed][key] for seed in seeds if not np.isnan(data[condition][seed][key])]
                  for condition in (BASE, PLANNER)]
        axis.boxplot(values, tick_labels=["arbiter", "planner v7"])
        axis.set_title(label)
        axis.grid(axis="y", alpha=0.3)
    fig.tight_layout()
    figures.save(fig, name, cfg)


def run(cfg):
    figures.setup(cfg)
    data, seeds = load(cfg)
    late = [seed for seed in seeds if data[PLANNER][seed]["delay_p90"] >= LATE_P90_MS]
    answered = len(late) <= LATE_LIMIT_SHARE * len(seeds)
    figure(cfg, data, seeds, PRIMARY, "primary.png")
    figure(cfg, data, seeds, SECONDARY, "secondary.png")

    builder = report.ReportBuilder(cfg, title="Planner v7 against the arbiter, with the simplest creature")
    builder.purpose("Compare the v7 planner creature with the arbiter creature, both with hunger, sleep and pain only and no OBSERVE "
                    "(recipe: docs/experiments/a6_scene_v7_recipe.md, epic #139).")
    builder.assumptions("The planner settings and the value are untuned and the planner does not learn: v7 was trained before the test "
                        "on collection trials, while the arbiter starts each life empty. One creature per trial, mid density, cap 30,000 "
                        "cycles, nodes c7, c8 and c10. Tedium was removed after a test result of v6, so these results do not compare "
                        "with those of creatures with tedium.")
    builder.hypotheses("v7 creatures live more cognitive cycles and eat more food per 1000 cycles than arbiter creatures of the same seed.")
    builder.result("Validity: decision delay", f"{len(late)} of {len(seeds)} v7 trials have a 90th-percentile delay of "
                   f"{LATE_P90_MS} ms or more. " + ("The run can answer the question." if answered else
                   "This is more than 20%: the run does not answer the question."))
    builder.result("Primary measures (all pairs)", comparison_table(data, seeds, PRIMARY, answered), figure="primary.png")
    on_time = [seed for seed in seeds if seed not in late]
    if late and on_time:
        builder.result(f"Primary measures without the {len(late)} late trials", comparison_table(data, on_time, PRIMARY, False))
    builder.result("Secondary measures (descriptive)", comparison_table(data, seeds, SECONDARY, False), figure="secondary.png")
    builder.result("Cause of death", cause_counts(data, seeds))
    builder.result("Trials", validity_table(data, seeds))
    builder.result("EAT outcomes by object (descriptive)", eat_outcomes(cfg))
    builder.result("Other tests of the primary measures (added after the results were seen)", sensitivity_table(data, seeds))
    if answered:
        readings = [f"- {label}: {verdict(*paired(data, seeds, key)[1:3])}." for key, label in PRIMARY]
        builder.analysis("Reading rule of the recipe:\n\n" + "\n".join(readings))
        builder.analysis("\n" + POST_HOC)
    else:
        builder.analysis("Too many v7 trials were late. The reading rule is not applied.")
    builder.write()
