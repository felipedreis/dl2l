"""Inside the runs of a6_planner_v7_arbiter: drive curves, places, stays near a cactus, and what follows a cactus bite
(docs/reports/a6_v7_deep_dive.md). Descriptive, made after the results were seen; no new run.
Run: PYTHONPATH=analysis python3 -m analysis.diagnostics.a6_v7_deep_dive"""
from pathlib import Path

import duckdb
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np

DATA = "ml/data_a6_planner_v7_arbiter"
FIGURES = Path("docs/reports/figures/a6_v7_deep_dive")
ARMS = ("arbiter", "planner_v7")
NAMES = {"arbiter": "arbiter", "planner_v7": "planner v7"}
COLORS = {"arbiter": "#555555", "planner_v7": "#eb6834"}   # the colours of the experiment spec
STYLES = {"arbiter": "--", "planner_v7": "-"}
FOOD = "('RED_APPLE', 'GREEN_APPLE')"
TABLES = ("decision_steps", "decision_percepts", "drive_outcomes", "behavioural_efficiency", "body_states", "run_info", "drives")
CELL = 100          # world units of a cell when places are counted
STAY_GAP = 10       # a stay near a cactus goes on over at most this many cycles without sensing it
WRAP = 500          # a longer single move is a jump over the border: the world wraps
RESAMPLES = 5000
ACTS = ("EAT", "WANDER", "AVOID", "ESCAPE", "APPROACH", "SLEEP")
STEPS_AFTER_BITE = 60


def build():
    db = duckdb.connect()
    for table in TABLES:
        arms = " union all by name ".join(
            f"select '{arm}' as arm, * from read_parquet('{DATA}/{arm}/trial_*/{table}.parquet', union_by_name=true)" for arm in ARMS)
        db.execute(f"create table {table} as {arms}")
    db.execute("""create table clock as select arm, trial, time, row_number() over (partition by arm, trial order by time) as cycle
        from behavioural_efficiency""")
    db.execute("""create table life as select arm, trial, any_value(seed) as seed, max(cycle) as cycles
        from run_info join clock using (arm, trial) group by arm, trial""")
    db.execute("""create table sensed as select arm, trial, cycle, object_key, any_value(object_type) as kind, bool_or(contact) as contact
        from decision_percepts group by arm, trial, cycle, object_key""")
    db.execute(f"""create table scene as select s.arm, s.trial, s.cycle, s.action, s.object_type as target, s.h_hunger, s.h_pain, s.h_sleep,
            coalesce(o.cactus_contact, false) as cactus_contact, coalesce(o.aloe, false) as aloe, coalesce(o.aloe_contact, false) as aloe_contact,
            row_number() over (partition by s.arm, s.trial order by s.cycle) as step
        from decision_steps s left join (select arm, trial, cycle, bool_or(kind = 'CACTUS' and contact) as cactus_contact,
            bool_or(kind = 'ALOE') as aloe, bool_or(kind = 'ALOE' and contact) as aloe_contact from sensed group by arm, trial, cycle) o
        using (arm, trial, cycle)""")
    db.execute(f"""create table stays as with marked as (select arm, trial, object_key, cycle,
            case when cycle - lag(cycle) over (partition by arm, trial, object_key order by cycle) <= {STAY_GAP} then 0 else 1 end as fresh
            from sensed where kind = 'CACTUS'),
        numbered as (select *, sum(fresh) over (partition by arm, trial, object_key order by cycle) as stay from marked)
        select arm, trial, object_key, stay, min(cycle) as first_cycle, max(cycle) as last_cycle, max(cycle) - min(cycle) + 1 as length
        from numbered group by arm, trial, object_key, stay""")
    db.execute("""create table meals as select d.arm, d.trial, d.object_type, -d.d_hunger as relief, max(c.cycle) as cycle
        from drive_outcomes d join clock c on c.arm = d.arm and c.trial = d.trial and c.time <= d.time
        where d.action = 'EAT' and d.d_hunger < 0 group by d.arm, d.trial, d.seq, d.object_type, d.d_hunger""")
    db.execute(f"""create table places as select arm, trial, count(distinct floor(final_x / {CELL}) * 1000 + floor(final_y / {CELL})) as cells,
        sum(move) filter (move < {WRAP}) as path
        from (select *, sqrt((final_x - init_x) ** 2 + (final_y - init_y) ** 2) as move from body_states) group by arm, trial""")
    return db


def frame(db, query):
    return db.execute(query).df()


def runs(db):
    table = frame(db, """select l.arm, l.trial, l.seed, l.cycles,
            (select coalesce(sum(relief), 0) from meals m where m.arm = l.arm and m.trial = l.trial) as relief,
            (select count(*) from meals m where m.arm = l.arm and m.trial = l.trial) as meals,
            (select coalesce(max(length), 0) from stays s where s.arm = l.arm and s.trial = l.trial) as longest,
            (select count(distinct object_key) from sensed o where o.arm = l.arm and o.trial = l.trial and kind <> 'self') as objects,
            (select count(distinct object_key) from sensed o where o.arm = l.arm and o.trial = l.trial and kind in ('RED_APPLE', 'GREEN_APPLE')) as food_found,
            p.cells, p.path
        from life l join places p using (arm, trial) order by l.arm, l.seed""")
    thousand = table.cycles / 1000
    return table.assign(stay_share=table.longest / table.cycles, cells_rate=table.cells / thousand, path_rate=table.path / thousand,
                        objects_rate=table.objects / thousand, food_rate=table.food_found / thousand, meals_rate=table.meals / thousand)


def paired(table, key):
    wide = table.pivot(index="seed", columns="arm", values=key)
    diffs = (wide["planner_v7"] - wide["arbiter"]).to_numpy()
    means = np.random.default_rng(0).choice(diffs, (RESAMPLES, len(diffs))).mean(axis=1)
    return wide["arbiter"].mean(), wide["planner_v7"].mean(), diffs.mean(), *np.percentile(means, [2.5, 97.5])


def numbers(db, table):
    print("| measure | arbiter | planner v7 | difference | 95% interval |\n|---|---|---|---|---|")
    for key, label in (("stay_share", "longest stay near one cactus, share of life"), ("cells", "places visited"),
                       ("cells_rate", "places per 1000 cycles"), ("path_rate", "path length per 1000 cycles"),
                       ("objects_rate", "objects found per 1000 cycles"), ("food_rate", "food items found per 1000 cycles"),
                       ("meals", "meals per life"), ("relief", "hunger removed per life")):
        base, planner, mean, low, high = paired(table, key)
        print(f"| {label} | {base:.2f} | {planner:.2f} | {mean:+.2f} | [{low:.2f}, {high:.2f}] |")
    for arm, group in table.groupby("arm"):
        print(arm, "no meal:", (group.meals == 0).sum(), " over half of life near one cactus:", (group.stay_share > 0.5).sum(),
              " corr(life, hunger removed):", round(np.corrcoef(group.cycles, group.relief)[0, 1], 4),
              " rank corr(life, stay share):", round(group.cycles.rank().corr(group.stay_share.rank()), 2))
    print(frame(db, f"""with items as (select arm, trial, object_key, bool_or(contact) as touched from sensed where kind in {FOOD} group by all),
            eaten as (select arm, count(*) as meals from meals group by arm)
        select arm, count(*) as found, sum(touched::int) as touched, any_value(meals) as meals from items join eaten using (arm) group by arm""").to_string())
    print(frame(db, """select arm, avg((h_pain > 0.205)::int) as share_pain, max(h_sleep) as max_sleep from scene group by arm""").to_string())
    print(frame(db, """with long as (select distinct arm, trial, unnest(range(first_cycle, last_cycle + 1)) as cycle from stays where length >= 500),
            share as (select l.arm, l.trial, count(cycle) * 1.0 / any_value(cycles) as share, coalesce(max(cycle), 0) > any_value(cycles) - 100 as died_there,
                any_value(cycles) - count(cycle) as free from life l left join long using (arm, trial) group by l.arm, l.trial)
        select arm, avg(share) as life_in_long_stays, avg(free) as cycles_outside, sum(died_there::int) as died_in_long_stay from share group by arm""").to_string())
    print(frame(db, """with long as (select distinct arm, trial, unnest(range(first_cycle, last_cycle + 1)) as cycle from stays where length >= 500),
            inside as (select arm, count(*) as cycles from long group by arm), total as (select arm, sum(cycles) as cycles from life group by arm),
            eaten as (select m.arm, count(*) as meals, count(l.cycle) as meals_inside from meals m
                left join long l on l.arm = m.arm and l.trial = m.trial and l.cycle = m.cycle group by m.arm)
        select e.arm, meals, meals_inside, meals_inside * 1000.0 / i.cycles as per_1000_inside,
            (meals - meals_inside) * 1000.0 / (t.cycles - i.cycles) as per_1000_outside
        from eaten e join inside i on i.arm = e.arm join total t on t.arm = e.arm""").to_string())
    bitten = """(select *, cycle - max(case when action = 'EAT' and target = 'CACTUS' then cycle end)
        over (partition by arm, trial order by cycle rows between unbounded preceding and 1 preceding) as since from scene)"""
    print(frame(db, f"""select arm, case when since <= 30 then '1: 30 cycles or less' when since is null then '3: no bite before' else '2: later' end as last_bite,
            count(*) filter (aloe_contact) as contact, avg((action = 'EAT' and target = 'ALOE')::int) filter (aloe_contact) as eats,
            count(*) filter (aloe and not aloe_contact) as near, avg((action = 'APPROACH' and target = 'ALOE')::int) filter (aloe and not aloe_contact) as approaches
        from {bitten} group by 1, 2 order by 2, 1""").to_string())
    print(frame(db, f"""select arm, count(*) as aloe_eats, sum((h_pain > 0.205)::int) as with_pain, sum((since <= 30)::int) as after_bite
        from {bitten} where action = 'EAT' and target = 'ALOE' group by arm""").to_string())


def style(axis, grid="y"):
    axis.spines[["top", "right"]].set_visible(False)
    axis.grid(axis=grid, color="#e6e6e6", linewidth=0.6)
    axis.set_axisbelow(True)


def save(figure, name):
    FIGURES.mkdir(parents=True, exist_ok=True)
    figure.savefig(FIGURES / name, dpi=150, bbox_inches="tight")
    plt.close(figure)


def drive_curve(db, arm, trial):
    return frame(db, f"""select step, cycle, h_hunger, h_pain, h_sleep from scene where arm = '{arm}' and trial = {trial} order by cycle""")


def longest_runs(table, arm, count):
    return table[table.arm == arm].nlargest(count, "cycles")


def shade_stays(db, axis, arm, trial, minimum=500):
    for first, last in db.execute(f"""select first_cycle, last_cycle from stays where arm = '{arm}' and trial = {trial}
            and length >= {minimum}""").fetchall():
        axis.axvspan(first, last, color="#257de0", alpha=0.13, linewidth=0)


def mark_meals(db, axis, arm, trial):
    meals = frame(db, f"select cycle, relief from meals where arm = '{arm}' and trial = {trial}")
    axis.plot(meals.cycle, np.full(len(meals), 7.35), linestyle="", marker="v", markersize=6, color="#008a17")


def figure_hunger(db, table):
    figure, axes = plt.subplots(3, 2, figsize=(11, 7.5), sharex=True, sharey=True)
    for column, arm in enumerate(ARMS):
        for row, run in enumerate(longest_runs(table, arm, 3).itertuples()):
            axis = axes[row, column]
            shade_stays(db, axis, arm, run.trial)
            curve = drive_curve(db, arm, run.trial)
            axis.plot(curve.cycle, curve.h_hunger, color=COLORS[arm], linewidth=1.8)
            mark_meals(db, axis, arm, run.trial)
            axis.set_title(f"{NAMES[arm]}, seed {run.seed}: {run.cycles:,} cycles, {run.meals} meals", fontsize=10, loc="left")
            axis.set_ylim(0, 7.8)
            style(axis)
    for axis in axes[:, 0]:
        axis.set_ylabel("hunger")
    for axis in axes[-1]:
        axis.set_xlabel("cognitive cycle")
    figure.suptitle("Hunger in the three longest runs of each arm\ngreen triangle: a meal; blue band: 500 cycles or more near the same cactus; death at 7",
                    fontsize=11, x=0.06, ha="left")
    figure.tight_layout()
    save(figure, "01_hunger_long_runs.png")


def figure_drives(db, table):
    figure, axes = plt.subplots(3, 2, figsize=(11, 6.5), sharex=True, sharey="row")
    for column, arm in enumerate(ARMS):
        run = longest_runs(table, arm, 1).iloc[0]
        curve = drive_curve(db, arm, run.trial)
        for row, drive in enumerate(("hunger", "pain", "sleep")):
            axis = axes[row, column]
            axis.plot(curve.cycle, curve[f"h_{drive}"], color=COLORS[arm], linewidth=1.8 if drive == "hunger" else 0.8)
            style(axis)
            axes[row, 0].set_ylabel(drive)
        axes[0, column].set_title(f"{NAMES[arm]}, seed {run.seed} (longest run)", fontsize=10, loc="left")
        axes[-1, column].set_xlabel("cognitive cycle")
    figure.tight_layout()
    save(figure, "02_drives_longest.png")


def figure_all_runs(db, table):
    figure, axes = plt.subplots(1, 3, figsize=(13, 4))
    grid = np.arange(0, 10001, 50)
    for axis, arm in zip(axes, ARMS):
        curves = []
        for run in table[table.arm == arm].itertuples():
            curve = drive_curve(db, arm, run.trial)
            axis.plot(curve.cycle, curve.h_hunger, color=COLORS[arm], linewidth=0.7, alpha=0.45)
            curves.append(np.interp(grid, curve.cycle, curve.h_hunger, right=np.nan))
        alive = np.sum(~np.isnan(curves), axis=0)
        axis.plot(grid[alive >= 15], np.nanmedian(np.array(curves)[:, alive >= 15], axis=0), color="black", linewidth=2.2)
        axis.set_title(f"{NAMES[arm]}: hunger of the 30 runs", fontsize=10, loc="left")
        axis.set_ylabel("hunger")
        axis.set_xlim(0, 10000)
        axis.set_ylim(0, 7.3)
    for arm in ARMS:
        lives = np.sort(table[table.arm == arm].cycles)
        axes[2].step(np.r_[0, lives], np.r_[30, np.arange(29, -1, -1)], where="post", color=COLORS[arm], linestyle=STYLES[arm],
                     linewidth=2, label=NAMES[arm])
    axes[2].set_title("creatures alive", fontsize=10, loc="left")
    axes[2].set_xlim(0, 10000)
    axes[2].legend(frameon=False)
    for axis in axes:
        axis.set_xlabel("cognitive cycle")
        style(axis)
    figure.tight_layout()
    save(figure, "03_all_runs.png")


def figure_paths(db, table):
    seeds = [longest_runs(table, arm, 1).iloc[0].seed for arm in ARMS]
    middle = table[table.arm == "arbiter"].sort_values("cycles").iloc[15].seed
    seeds.append(middle)
    figure, axes = plt.subplots(len(seeds), 2, figsize=(9, 3.9 * len(seeds)), sharex=True, sharey=True)
    for row, seed in enumerate(seeds):
        for column, arm in enumerate(ARMS):
            axis = axes[row, column]
            run = table[(table.arm == arm) & (table.seed == seed)].iloc[0]
            path = frame(db, f"select final_x, final_y from body_states where arm = '{arm}' and trial = {run.trial} order by time")
            start, end = path.iloc[0].copy(), path.iloc[-1].copy()
            jumps = np.hypot(path.final_x.diff(), path.final_y.diff()) > WRAP
            path.loc[jumps, ["final_x", "final_y"]] = np.nan
            axis.plot(path.final_x, path.final_y, color=COLORS[arm], linewidth=0.6, alpha=0.8)
            axis.plot(*start, marker="o", markersize=8, color="#257de0", markeredgecolor="white")
            axis.plot(*end, marker="X", markersize=9, color="black", markeredgecolor="white")
            axis.set_title(f"{NAMES[arm]}, seed {seed}: {run.cells} places, meals: {run.meals},\nlongest stay {run.stay_share:.0%} of life",
                           fontsize=9, loc="left")
            axis.set_aspect("equal")
            style(axis, "both")
    figure.suptitle("Paths for the same seeds. Blue circle: start; black cross: death; the world wraps at its borders", fontsize=11, x=0.06, ha="left")
    figure.tight_layout()
    save(figure, "04_paths.png")


def figure_pairs(table):
    measures = (("stay_share", "longest stay near one cactus,\nshare of life"), ("cells_rate", "places per 1000 cycles"),
                ("food_rate", "food items found per 1000 cycles"), ("cycles", "cycles lived"))
    figure, axes = plt.subplots(1, 4, figsize=(13, 4))
    for axis, (key, label) in zip(axes, measures):
        wide = table.pivot(index="seed", columns="arm", values=key)
        axis.plot([0, 1], wide[list(ARMS)].to_numpy().T, color="#c4c4c4", linewidth=0.8)
        for place, arm in enumerate(ARMS):
            axis.plot(np.full(len(wide), place), wide[arm], linestyle="", marker="o", markersize=6, color=COLORS[arm], markeredgecolor="white")
            axis.plot([place - 0.17, place + 0.17], [wide[arm].mean()] * 2, color="black", linewidth=2.5)
        axis.set_xticks([0, 1], [NAMES[arm] for arm in ARMS])
        axis.set_xlim(-0.4, 1.4)
        axis.set_ylim(bottom=0)
        axis.set_title(label, fontsize=10, loc="left")
        style(axis)
    figure.suptitle("One line per seed; black bar: mean", fontsize=10, x=0.04, ha="left")
    figure.tight_layout()
    save(figure, "05_pairs.png")


def busiest_window(db, arm, trial, width):
    return db.execute(f"""select a.cycle from scene a join scene b on a.arm = b.arm and a.trial = b.trial and b.cycle between a.cycle and a.cycle + {width}
        where a.arm = '{arm}' and a.trial = {trial} and b.action = 'EAT' and b.target = 'CACTUS' group by a.cycle
        order by count(*) desc, a.cycle limit 1""").fetchone()[0]


def figure_close_up(db, table, width=150):
    figure, axes = plt.subplots(2, 2, figsize=(13, 5.6), sharey="row", height_ratios=(2, 1))
    for column, arm in enumerate(ARMS):
        run = longest_runs(table, arm, 1).iloc[0]
        start = busiest_window(db, arm, run.trial, width)
        part = frame(db, f"""select * from scene where arm = '{arm}' and trial = {run.trial} and cycle between {start} and {start + width}""")
        for level, act in enumerate(reversed(ACTS)):
            rows = part[part.action == act]
            for kind, color in (("CACTUS", COLORS[arm]), (None, "#b5b5b5")):
                chosen = rows[rows.target == "CACTUS"] if kind else rows[rows.target != "CACTUS"]
                axes[0, column].plot(chosen.cycle, np.full(len(chosen), level), linestyle="", marker="|", markersize=13,
                                     markeredgewidth=1.8, color=color)
        axes[0, column].set_yticks(range(len(ACTS)), reversed(ACTS))
        axes[0, column].set_title(f"{NAMES[arm]}, seed {run.seed}, cycles {start} to {start + width}\ncoloured: target is a cactus; light grey: other target",
                                  fontsize=10, loc="left")
        axes[1, column].plot(part.cycle, part.h_pain, color=COLORS[arm], linewidth=1.5)
        axes[1, column].set_xlabel("cognitive cycle")
        style(axes[0, column], "x")
        style(axes[1, column])
    axes[1, 0].set_ylabel("pain at the decision")
    figure.tight_layout()
    save(figure, "06_close_up.png")


def after_bite(db):
    return frame(db, f"""select b.arm, n.step - b.step as later, avg((n.action = 'EAT' and n.target = 'CACTUS')::int) as bites_again,
            avg((n.action in ('AVOID', 'ESCAPE'))::int) as moves_away, avg((n.target = 'ALOE')::int) as targets_aloe,
            avg((n.action = 'EAT' and n.target = 'ALOE')::int) as eats_aloe, avg(n.aloe::int) as aloe_near, count(*) as bites
        from scene b join scene n on n.arm = b.arm and n.trial = b.trial and n.step between b.step + 1 and b.step + {STEPS_AFTER_BITE}
        where b.action = 'EAT' and b.target = 'CACTUS' group by b.arm, later order by b.arm, later""")


def figure_after_bite(after):
    panels = (("bites_again", "bites the cactus again"), ("moves_away", "AVOID or ESCAPE"), ("aloe_near", "an aloe is sensed"),
              ("targets_aloe", "acts on an aloe"))
    figure, axes = plt.subplots(1, 4, figsize=(14, 3.8))
    for axis, (key, label) in zip(axes, panels):
        for arm in ARMS:
            part = after[after.arm == arm]
            axis.plot(part.later, 100 * part[key], color=COLORS[arm], linestyle=STYLES[arm], linewidth=2, label=NAMES[arm])
        axis.set_title(label, fontsize=10, loc="left")
        axis.set_xlabel("decisions after a cactus bite")
        axis.set_ylim(bottom=0)
        style(axis)
    axes[0].set_ylabel("% of decisions")
    axes[0].legend(frameon=False)
    figure.tight_layout()
    save(figure, "07_after_bite.png")


def figure_acts_by_hunger(db):
    shares = frame(db, """select arm, least(floor(h_hunger), 6) as level, action, count(*) * 100.0 / sum(count(*)) over (partition by arm, least(floor(h_hunger), 6)) as share
        from (select arm, h_hunger, action from scene) group by arm, level, action""")
    figure, axes = plt.subplots(1, 6, figsize=(15, 3.5), sharey=True)
    for axis, act in zip(axes, ACTS):
        for arm in ARMS:
            part = shares[(shares.arm == arm) & (shares.action == act)].sort_values("level")
            axis.plot(part.level + 0.5, part.share, color=COLORS[arm], linestyle=STYLES[arm], linewidth=2, marker="o", markersize=5, label=NAMES[arm])
        axis.set_title(act, fontsize=10, loc="left")
        axis.set_xlabel("hunger")
        style(axis)
    axes[0].set_ylabel("% of decisions")
    axes[0].legend(frameon=False)
    figure.tight_layout()
    save(figure, "08_acts_by_hunger.png")


def main():
    db = build()
    table = runs(db)
    numbers(db, table)
    after = after_bite(db)
    print(after[after.later.isin([1, 2, 5, 10, 30, 60])].round(4).to_string())
    figure_hunger(db, table)
    figure_drives(db, table)
    figure_all_runs(db, table)
    figure_paths(db, table)
    figure_pairs(table)
    figure_close_up(db, table)
    figure_after_bite(after)
    figure_acts_by_hunger(db)


if __name__ == "__main__":
    main()
