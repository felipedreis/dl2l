"""Pilot of the pain recovery rate (docs/experiments/pain_clock_pilot_recipe.md, epic #139). Written before the results."""
import glob

import duckdb
import matplotlib.pyplot as plt
import numpy as np

from dl2l_analysis import figures, report

RAISED = 0.205      # just above the level where the recovery stops
HIGH = 2.0
MAX_HIGH_SHARE = 0.10
MIN_NEXT_PAIN = 0.5
STAY_GAP = 10       # cycles without sensing the cactus that do not end a stay
FOOD = "('RED_APPLE', 'GREEN_APPLE')"


def table(path, name):
    return f"read_parquet('{path}/{name}.parquet')"


def rows(query):
    return duckdb.sql(query).df()


def one(query):
    return duckdb.sql(query).fetchall()[0]


def load_run(path):
    steps = rows(f"""select cycle, action, object_type, h_hunger, h_sleep, h_pain,
        lead(h_pain) over (order by cycle) as next_pain from {table(path, 'decision_steps')} order by cycle""")
    cycles = one(f"select count(*) from {table(path, 'behavioural_efficiency')}")[0]
    pace = one(f"""select median(gap) from (select time - lag(time) over (order by time) as gap
        from {table(path, 'behavioural_efficiency')})""")[0]
    meals = one(f"select count(*) from {table(path, 'drive_outcomes')} where action = 'EAT' and d_hunger < 0")[0]
    touch_events = one(f"""select count(*) from {table(path, 'drive_outcomes')}
        where action = 'BASELINE' and object_type = 'CACTUS' and d_pain > 0""")[0]
    contact, contact_bites = one(f"""with near as (select distinct cycle from {table(path, 'decision_percepts')}
            where object_type = 'CACTUS' and contact)
        select count(*), coalesce(sum((action = 'EAT' and object_type = 'CACTUS')::int), 0)
        from {table(path, 'decision_steps')} join near using (cycle)""")
    stay = one(f"""with marked as (select object_key, cycle, case when cycle - lag(cycle) over (partition by object_key order by cycle) <= {STAY_GAP}
                then 0 else 1 end as fresh from (select distinct object_key, cycle from {table(path, 'decision_percepts')} where object_type = 'CACTUS')),
            numbered as (select *, sum(fresh) over (partition by object_key order by cycle) as stay from marked)
        select coalesce(max(length), 0) from (select max(cycle) - min(cycle) + 1 as length from numbered group by object_key, stay)""")[0]
    hunger, sleep = one(f"select final_hunger, final_sleep from {table(path, 'drives')} order by time desc limit 1")
    cause = "hunger" if hunger >= 6.9 else "sleep" if sleep >= 6.9 else "cap" if cycles >= 30000 else "unknown"
    bite = (steps.action == "EAT") & (steps.object_type == "CACTUS")
    aloe = (steps.action == "EAT") & (steps.object_type == "ALOE")
    return dict(steps=steps, cycles=cycles, pace=pace, meals=meals, touch_events=touch_events, cause=cause,
                raised=float((steps.h_pain > RAISED).mean()), high=float((steps.h_pain > HIGH).mean()),
                median=float(steps.h_pain.median()), p95=float(steps.h_pain.quantile(0.95)), highest=float(steps.h_pain.max()),
                bites=int(bite.sum()), next_pain=steps.next_pain[bite].dropna().to_numpy(),
                bite_share=contact_bites / contact if contact else float("nan"),
                aloe=int(aloe.sum()), aloe_raised=int((aloe & (steps.h_pain > RAISED)).sum()), stay=stay / cycles)


def load(cfg):
    data = {}
    for condition in cfg.conditions:
        runs = {}
        for path in glob.glob(f"{cfg.data_dir_for(condition.key)}/{condition.key}/trial_*"):
            runs[one(f"select seed from {table(path, 'run_info')}")[0]] = load_run(path)
        if len(runs) != cfg.trials:
            raise RuntimeError(f"{condition.key}: the recipe needs {cfg.trials} runs, found {len(runs)}")
        data[condition.key] = dict(sorted(runs.items()))
    return data


def figure_pain(cfg, data):
    """Pain at every decision of every run: one row per seed, one column per condition."""
    seeds = list(next(iter(data.values())))
    longest = max(run["cycles"] for runs in data.values() for run in runs.values())
    figure, axes = plt.subplots(len(seeds), len(cfg.conditions), figsize=(13, 1.75 * len(seeds) + 0.8), sharex=True, sharey=True)
    for column, condition in enumerate(cfg.conditions):
        for row, seed in enumerate(seeds):
            axis, steps = axes[row, column], data[condition.key][seed]["steps"]
            axis.plot(steps.cycle, steps.h_pain, color=condition.color, linewidth=0.7)
            axis.set_xlim(0, longest)
            axis.set_ylim(0, 7.3)
            axis.grid(axis="y", color="#e6e6e6", linewidth=0.6)
            axis.spines[["top", "right"]].set_visible(False)
            axes[row, 0].set_ylabel(f"seed {seed}\npain", fontsize=9)
        axes[0, column].set_title(condition.label, fontsize=11, loc="left")
        axes[-1, column].set_xlabel("cognitive cycle")
    figure.tight_layout()
    figures.save(figure, "01_pain_over_time.png", cfg)


def figure_drives(cfg, data):
    """Pain and hunger of the run with the median life of each condition."""
    figure, axes = plt.subplots(2, len(cfg.conditions), figsize=(13, 5), sharex=True, sharey="row")
    for column, condition in enumerate(cfg.conditions):
        ordered = sorted(data[condition.key].items(), key=lambda item: item[1]["cycles"])
        seed, run = ordered[len(ordered) // 2]
        steps = run["steps"]
        for row, drive in enumerate(("h_pain", "h_hunger")):
            axes[row, column].plot(steps.cycle, steps[drive], color=condition.color, linewidth=0.8 if row == 0 else 1.8)
            axes[row, column].grid(axis="y", color="#e6e6e6", linewidth=0.6)
            axes[row, column].spines[["top", "right"]].set_visible(False)
        bites = steps[(steps.action == "EAT") & (steps.object_type == "CACTUS")]
        axes[0, column].plot(bites.cycle, np.full(len(bites), 7.15), linestyle="", marker="|", color="black", markersize=6)
        axes[0, column].set_title(f"{condition.label}, seed {seed}\nblack marks: EAT cactus", fontsize=10, loc="left")
        axes[1, column].set_xlabel("cognitive cycle")
    axes[0, 0].set_ylabel("pain")
    axes[1, 0].set_ylabel("hunger")
    figure.tight_layout()
    figures.save(figure, "02_pain_and_hunger.png", cfg)


def mean(runs, key):
    return float(np.nanmean([run[key] for run in runs.values()]))


def after_bite(runs):
    return np.concatenate([run["next_pain"] for run in runs.values()])


def pain_table(cfg, data):
    lines = ["| condition | decisions above 0.205 | above 2 | median | 95th percentile | maximum | bites | median pain after a bite | usable |",
             "|---" * 9 + "|"]
    for condition in cfg.conditions:
        runs, pains = data[condition.key], after_bite(data[condition.key])
        next_pain = float(np.median(pains)) if len(pains) else float("nan")
        usable = "yes" if mean(runs, "high") <= MAX_HIGH_SHARE and next_pain >= MIN_NEXT_PAIN else "no"
        lines.append(f"| {condition.label} | {mean(runs, 'raised'):.1%} | {mean(runs, 'high'):.1%} | {mean(runs, 'median'):.2f} | "
                     f"{mean(runs, 'p95'):.2f} | {max(run['highest'] for run in runs.values()):.2f} | {len(pains)} | {next_pain:.2f} | {usable} |")
    return "\n".join(lines)


def behaviour_table(cfg, data):
    lines = ["| condition | EAT cactus when in contact | aloe EAT | with raised pain | longest cactus stay, share of life | meals | cycles lived |",
             "|---" * 7 + "|"]
    for condition in cfg.conditions:
        runs = data[condition.key]
        lines.append(f"| {condition.label} | {mean(runs, 'bite_share'):.1%} | {sum(run['aloe'] for run in runs.values())} | "
                     f"{sum(run['aloe_raised'] for run in runs.values())} | {mean(runs, 'stay'):.2f} | {mean(runs, 'meals'):.1f} | {mean(runs, 'cycles'):,.0f} |")
    return "\n".join(lines)


def validity_table(cfg, data):
    lines = ["| condition | seed | cycles | median cycle (ms) | cause of death | contact pain events | above 2 | valid |", "|---" * 8 + "|"]
    for condition in cfg.conditions:
        for seed, run in data[condition.key].items():
            valid = run["cause"] != "unknown" and 28 <= run["pace"] <= 40
            lines.append(f"| {condition.label} | {seed} | {run['cycles']:,} | {run['pace']:.0f} | {run['cause']} | {run['touch_events']} | "
                         f"{run['high']:.1%} | {'yes' if valid else 'NO'} |")
    return "\n".join(lines)


def run(cfg):
    figures.setup(cfg)
    data = load(cfg)
    figure_pain(cfg, data)
    figure_drives(cfg, data)
    builder = report.ReportBuilder(cfg, "Pilot: the rate of pain recovery")
    builder.purpose("Choose a recovery rate that gives a pain that the creature can feel, but that does not stay near the maximum "
                    "(`docs/experiments/pain_clock_pilot_recipe.md`).")
    builder.assumptions("The runs keep about 30 cognitive cycles per second. Arbiter only, simplest creature, 6 runs for each condition, local.")
    builder.hypotheses("None. This is a pilot. A rate is usable if at most 10% of the decisions have pain above 2 (mean of the runs) and the "
                       "median pain at the decision after a bite is at least 0.5.")
    builder.result("Pain over time", "Pain at each decision. One row for each seed.", "01_pain_over_time.png")
    builder.result("Pain levels", pain_table(cfg, data))
    builder.result("Pain and hunger of one run", "The run with the median life (the longer of the two middle runs).", "02_pain_and_hunger.png")
    builder.result("Behaviour (descriptive)", behaviour_table(cfg, data) + "\n\n6 runs are too few to compare lives or meals.")
    builder.result("Validity", validity_table(cfg, data))
    notes = cfg.fig_dir / "notes.md"
    builder.analysis(notes.read_text() if notes.exists() else "To be written after the results.")
    builder.write()
