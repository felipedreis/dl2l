"""Checks P1-P5 of docs/experiments/a6_approach_recipe.md on the CCAD run a6_approach (3 densities x seeds 20100-20107, approach
commitment 0.5, corrected perception). Descriptive only; no pass/fail.

Definitions (stated here because the recipe leaves them open):
- a run is a maximal sequence of APPROACH decisions of one creature on consecutive cycles with the same target object (`target_key`);
- a forced cycle is one with `executed_source` = OTHER_CANDIDATE and executed APPROACH. When the arbiter itself picks the committed APPROACH
  the cycle is logged CHOSEN (or VALUE_OF), so a commitment cannot be told from its forced cycles alone: a "committed run" is a run that
  holds at least one forced cycle;
- how a committed run ends is read from the creature's first decision after it: `no next decision` if there is none at the next cycle,
  `contact` if any entry of the target object in that cycle's candidate list says contact, `target left` if the object has no entry in that
  list, `maximum` if the run is 40 decisions or longer (the device's limit is 40 cycles, the arbiter's pick included), `other` otherwise.

Run: PYTHONPATH=. ml/.venv/bin/python -m analysis.diagnostics.a6_approach_checks --root <data_a6_approach> [--json out.json]"""
import argparse
import glob
import json

import duckdb
import numpy as np
import pandas as pd

DENSITIES = ("dense", "mid", "sparse")
RUN_LENGTHS = (1, 2, 3, 5, 10, 20, 30, 40)
MAX_CYCLES = 40


def files(root, table, densities=DENSITIES, trials=None):
    paths = [path for density in densities for path in sorted(glob.glob(f"{root}/{density}/trial_*/{table}.parquet"))]
    return [path for path in paths if trials is None or int(path.split("trial_")[-1].split("/")[0]) in trials]


def read(root, table, columns, trials=None):
    return duckdb.sql(f"select {', '.join(columns)} from read_parquet({files(root, table, trials=trials)!r}, union_by_name=true)").df()


def run_table(steps: pd.DataFrame) -> pd.DataFrame:
    """One row per run of consecutive APPROACH decisions on the same target: density, trial, creature, first cycle, length, object type."""
    steps = steps.sort_values(["condition", "trial", "creature_key", "cycle"]).reset_index(drop=True)
    is_approach = steps["action"].eq("APPROACH").to_numpy()
    same_creature = (steps["condition"].eq(steps["condition"].shift()) & steps["trial"].eq(steps["trial"].shift())
                     & steps["creature_key"].eq(steps["creature_key"].shift())).to_numpy()
    continues = (same_creature & steps["cycle"].eq(steps["cycle"].shift() + 1).to_numpy() & np.r_[False, is_approach[:-1]]
                 & is_approach & steps["target_key"].eq(steps["target_key"].shift()).to_numpy())
    approach_rows = steps[is_approach].copy()
    approach_rows["run_id"] = np.cumsum(~continues)[is_approach]
    return approach_rows.groupby("run_id").agg(condition=("condition", "first"), trial=("trial", "first"), creature_key=("creature_key", "first"),
                                               cycle=("cycle", "first"), length=("cycle", "size"), object_type=("object_type", "first"))


def commitment_table(steps: pd.DataFrame, percepts_of_target: pd.DataFrame) -> pd.DataFrame:
    """One row per committed run (a run that holds at least one forced cycle): density, object type, length, forced cycles, end reason.
    A cycle on which the arbiter itself picks the committed APPROACH is logged CHOSEN (or VALUE_OF), not OTHER_CANDIDATE, so a commitment
    is read as the whole run it lies in, not as its forced cycles alone."""
    steps = steps.sort_values(["condition", "trial", "creature_key", "cycle"]).reset_index(drop=True)
    steps["forced"] = (steps["executed_source"].eq("OTHER_CANDIDATE") & steps["action"].eq("APPROACH")).to_numpy()
    is_approach = steps["action"].eq("APPROACH").to_numpy()
    continues = (steps["condition"].eq(steps["condition"].shift()) & steps["trial"].eq(steps["trial"].shift())
                 & steps["creature_key"].eq(steps["creature_key"].shift()) & steps["cycle"].eq(steps["cycle"].shift() + 1)
                 & steps["target_key"].eq(steps["target_key"].shift())).to_numpy() & np.r_[False, is_approach[:-1]] & is_approach
    approach_rows = steps[is_approach].copy()
    approach_rows["run_id"] = np.cumsum(~continues)[is_approach]
    runs = approach_rows.groupby("run_id").agg(condition=("condition", "first"), trial=("trial", "first"), creature_key=("creature_key", "first"),
                                               first_cycle=("cycle", "first"), last_cycle=("cycle", "last"), length=("cycle", "size"),
                                               target_key=("target_key", "first"), object_type=("object_type", "first"), n_forced=("forced", "sum"))
    commitments = runs[runs["n_forced"] > 0].copy()
    next_decision = steps[["condition", "trial", "creature_key", "cycle"]].rename(columns={"cycle": "next_cycle"})
    commitments["next_cycle"] = commitments["last_cycle"] + 1
    commitments = commitments.merge(next_decision.assign(has_next=True), on=["condition", "trial", "creature_key", "next_cycle"], how="left")
    commitments["has_next"] = commitments["has_next"].fillna(False).astype(bool)
    target_next = percepts_of_target.rename(columns={"cycle": "next_cycle", "object_key": "target_key"})
    commitments = commitments.merge(target_next, on=["condition", "trial", "creature_key", "next_cycle", "target_key"], how="left")
    commitments["end"] = np.select(
        [~commitments["has_next"], commitments["any_contact"].fillna(False).astype(bool), commitments["any_contact"].isna(),
         commitments["length"] >= MAX_CYCLES],
        ["no next decision", "contact", "target left", "maximum"], "other")
    return commitments


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", required=True)
    parser.add_argument("--json", default=None)
    parser.add_argument("--compare-root", default=None, help="a6_collect2: only its train trials 1-6 are read (run lengths, for comparison)")
    args = parser.parse_args()
    out = {}
    steps = read(args.root, "decision_steps", ["condition", "trial", "creature_key", "cycle", "action", "object_type", "target_key", "h_hunger"])
    arbitration = read(args.root, "arbitration_decisions", ["condition", "trial", "creature_key", "cycle", "executed_action", "executed_source"])
    steps = steps.merge(arbitration, on=["condition", "trial", "creature_key", "cycle"], how="left", validate="one_to_one")
    assert steps["executed_action"].eq(steps["action"]).all(), "decision_steps and arbitration_decisions disagree on the executed act"
    print(f"decisions {len(steps):,}; trials {steps.groupby(['condition', 'trial']).ngroups}; creatures {steps.groupby(['condition', 'trial', 'creature_key']).ngroups}")

    print("\nP1 runs of consecutive APPROACH decisions on the same target (number of runs of at least L decisions)")
    runs = run_table(steps)
    out["P1"] = {}
    print("  density   " + "".join(f"{f'>={length}':>9}" for length in RUN_LENGTHS) + "   longest")
    for density in DENSITIES + ("all",):
        sub = runs if density == "all" else runs[runs["condition"].eq(density)]
        counts = {length: int((sub["length"] >= length).sum()) for length in RUN_LENGTHS}
        out["P1"][density] = dict(at_least=counts, longest=int(sub["length"].max()))
        print(f"  {density:<9} " + "".join(f"{counts[length]:>9}" for length in RUN_LENGTHS) + f"   {int(sub['length'].max())}")
    per_trial = runs.assign(long=runs["length"] >= 10).groupby(["condition", "trial"])["long"].sum()
    out["P1"]["runs_ge10_per_trial"] = {f"{c}/{t}": int(v) for (c, t), v in per_trial.items()}
    print("  runs >= 10 per trial (min, median, max):", int(per_trial.min()), float(per_trial.median()), int(per_trial.max()))
    per_creature = runs.assign(long=runs["length"] >= 10).groupby(["condition", "trial", "creature_key"])["long"].sum()
    out["P1"]["creatures_with_run_ge10"] = int((per_creature > 0).sum())
    print(f"  creatures with at least one run >= 10: {int((per_creature > 0).sum())} of {per_creature.size}")

    if args.compare_root:
        reference = run_table(read(args.compare_root, "decision_steps", ["condition", "trial", "creature_key", "cycle", "action", "object_type", "target_key"],
                                   trials=range(1, 7)))
        out["P1"]["a6_collect2_train"] = {length: int((reference["length"] >= length).sum()) for length in RUN_LENGTHS}
        print("  a6_collect2 train trials 1-6 (no device):", out["P1"]["a6_collect2_train"], "longest", int(reference["length"].max()))

    print("\nP2 forced cycles and how commitments end")
    forced = steps["executed_source"].eq("OTHER_CANDIDATE") & steps["action"].eq("APPROACH")
    sources = steps.groupby(["executed_source"]).size()
    out["P2"] = {"forced_share": {}, "sources": {k: int(v) for k, v in sources.items()}}
    for density in DENSITIES + ("all",):
        mask = np.ones(len(steps), bool) if density == "all" else steps["condition"].eq(density).to_numpy()
        share = float(forced[mask].mean())
        share_of_approach = float(forced[mask & steps["action"].eq("APPROACH").to_numpy()].mean())
        out["P2"]["forced_share"][density] = dict(of_decisions=share, of_approach=share_of_approach)
        print(f"  {density:<7} forced share of decisions {share:.3f}, of APPROACH decisions {share_of_approach:.3f}")
    print("  executed_source counts:", {k: int(v) for k, v in sources.items()})
    percepts = read(args.root, "decision_percepts", ["condition", "trial", "creature_key", "cycle", "object_key", "contact"])
    percepts_of_target = percepts.groupby(["condition", "trial", "creature_key", "cycle", "object_key"], sort=False)["contact"].any().rename("any_contact").reset_index()
    commitments = commitment_table(steps, percepts_of_target)
    ends = commitments.groupby(["condition", "end"]).size().unstack(fill_value=0)
    out["P2"]["committed_runs"] = int(len(commitments))
    out["P2"]["ends"] = {density: {k: int(v) for k, v in row.items()} for density, row in ends.iterrows()}
    out["P2"]["ends_all"] = {k: int(v) for k, v in commitments["end"].value_counts().items()}
    print(f"  committed runs {len(commitments):,} of {len(runs):,} runs; length median {commitments['length'].median():.0f}, mean {commitments['length'].mean():.1f}, "
          f"max {commitments['length'].max()}; forced cycles per committed run median {commitments['n_forced'].median():.0f}, max {commitments['n_forced'].max()}")
    print("  end of the committed runs by density:\n" + ends.to_string())
    print("  all:", out["P2"]["ends_all"])
    long_runs = runs[runs["length"] >= 10]
    long_committed = commitments[commitments["length"] >= 10]
    long_ends = long_committed["end"].value_counts().to_dict()
    out["P2"]["runs_ge10_with_forced"] = int(len(long_committed))
    out["P2"]["ends_runs_ge10"] = {k: int(v) for k, v in long_ends.items()}
    other = commitments[commitments["end"].eq("other")].merge(
        steps[["condition", "trial", "creature_key", "cycle", "action", "target_key", "executed_source"]].rename(
            columns={"cycle": "next_cycle", "target_key": "next_target", "action": "next_action", "executed_source": "next_source"}),
        on=["condition", "trial", "creature_key", "next_cycle"], how="left")
    out["P2"]["other_next_action"] = other["next_action"].value_counts().to_dict()
    print("  'other' ends (target present, no contact, run < 40): next action", out["P2"]["other_next_action"])
    print(f"  runs >= 10: {len(long_runs):,}, of which with forced cycles {len(long_committed):,}; their ends: {long_ends}")
    approach_sources = steps[steps["action"].eq("APPROACH")]["executed_source"].value_counts()
    out["P2"]["approach_sources"] = {k: int(v) for k, v in approach_sources.items()}

    print("\nP3 target types of the committed approaches (share of committed runs; share of forced cycles)")
    by_type = commitments["object_type"].value_counts(normalize=True).round(3)
    forced_types = steps[forced]["object_type"].value_counts(normalize=True).round(3)
    out["P3"] = {"committed_runs": by_type.to_dict(), "forced_cycles": forced_types.to_dict(),
                 "runs_ge10": runs[runs["length"] >= 10]["object_type"].value_counts(normalize=True).round(3).to_dict()}
    print("  committed runs:", by_type.to_dict())
    print("  runs >= 10:", out["P3"]["runs_ge10"])
    print("  forced cycles:", forced_types.to_dict())
    end_by_type = commitments.groupby(["object_type", "end"]).size().unstack(fill_value=0)
    out["P3"]["end_by_type"] = {t: {k: int(v) for k, v in row.items()} for t, row in end_by_type.iterrows()}
    print("  end by type:\n" + end_by_type.to_string())

    print("\nP4 survival and feeding")
    creatures = read(args.root, "creatures", ["condition", "trial", "creature_key", "lifetime_s", "died"])
    lives = steps.groupby(["condition", "trial", "creature_key"])["cycle"].max().rename("cycles").reset_index().merge(creatures, how="left")
    eats = steps[steps["action"].eq("EAT")].groupby(["condition", "trial", "creature_key"]).size().rename("eats").reset_index()
    lives = lives.merge(eats, how="left").fillna({"eats": 0})
    out["P4"] = {}
    for density in DENSITIES:
        sub = lives[lives["condition"].eq(density)]
        eaten = steps[steps["condition"].eq(density) & steps["action"].eq("EAT")]["object_type"].value_counts(normalize=True).round(3).to_dict()
        entry = dict(creatures=int(len(sub)), cycles_mean=float(sub["cycles"].mean()), cycles_min=int(sub["cycles"].min()), cycles_max=int(sub["cycles"].max()),
                     cycles_median=float(sub["cycles"].median()), died=int(sub["died"].sum()), lifetime_s_mean=float(sub["lifetime_s"].mean()),
                     eat_decisions_per_1000_cycles=float(1000 * sub["eats"].sum() / sub["cycles"].sum()), eat_share=float(steps[steps["condition"].eq(density)]["action"].eq("EAT").mean()),
                     eaten=eaten)
        out["P4"][density] = entry
        print(f"  {density:<7} creatures {entry['creatures']}, died {entry['died']}; cycles mean {entry['cycles_mean']:.0f} (median {entry['cycles_median']:.0f}, {entry['cycles_min']}-{entry['cycles_max']}); "
              f"EAT decisions per 1000 cycles {entry['eat_decisions_per_1000_cycles']:.1f} (share {entry['eat_share']:.4f}); eaten {eaten}")
    acts = steps["action"].value_counts(normalize=True).mul(100).round(1).to_dict()
    out["P4"]["acts_percent"] = acts
    print("  acts %:", acts)

    print("\nP5 hunger coverage (share of decisions at hunger >= 4 / >= 6)")
    out["P5"] = {}
    for density in DENSITIES + ("all",):
        sub = steps if density == "all" else steps[steps["condition"].eq(density)]
        entry = dict(ge4=float((sub["h_hunger"] >= 4).mean()), ge6=float((sub["h_hunger"] >= 6).mean()), decisions=int(len(sub)))
        out["P5"][density] = entry
        print(f"  {density:<7} {entry['ge4']:.3f} / {entry['ge6']:.3f} ({entry['decisions']:,} decisions)")
    if args.json:
        with open(args.json, "w") as handle:
            json.dump(out, handle, indent=1, default=str)


if __name__ == "__main__":
    main()
