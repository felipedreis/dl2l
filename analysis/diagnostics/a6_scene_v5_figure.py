"""Figures of docs/reports/a6_scene_v5_report.md from docs/reports/figures/a6_scene_v5/results.json (written by a6_scene_v5_compare.py).

comparison.png: every row on eight measurements, all validation transitions (rows labelled on the axis; black line = seed range).
by_target_sense.png: the neural rows and `copy` on four measurements, split by whether the target is seen, only smelled or touched.
Colours: the categorical slots of the dataviz reference palette (v3 blue and v4 aqua as in the earlier comparison figure)."""
import json

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.ticker import MaxNLocator

OUT = "docs/reports/figures/a6_scene_v5"
INK, MUTE, GRID, SURFACE = "#0b0b0b", "#52514e", "#e3e2de", "#fcfcfb"
GREY, BLUE, ORANGE, AQUA, YELLOW, MAGENTA = "#8a8985", "#2a78d6", "#eb6834", "#1baf7a", "#eda100", "#e87ba4"
ROWS = [("nothing changes", "copy", GREY), ("table", "table", GREY), ("gradient boosting (reference)", "gbm", ORANGE),
        ("v3 (old scenes)", "v3", BLUE), ("v4 (old scenes)", "v4", AQUA), ("v5: one step, sense flags", "v5", YELLOW),
        ("v6: 24-cycle window, sense flags", "v6", MAGENTA)]
PANELS = [("hunger_routine_mae", "Hunger error on non-eating cycles"), ("sleep_after_SLEEP_mae", "Sleep drive after a SLEEP"),
          ("tedium_WANDER_mae", "Tedium on WANDER"), ("hunger_cum_3", "Hunger error over 3 steps"),
          ("auc_all", "Does the object stay? (AUC, higher = better)"), ("dist_APPROACH", "Distance error of the target, APPROACH"),
          ("dist_other", "Distance error of the other objects"), ("jaccard_3", "Afforded sets after 3 steps (higher = better)")]
SPLIT_PANELS = [("dist_APPROACH", "Target distance error, APPROACH"), ("auc_all", "Does the object stay? (AUC)"),
                ("jaccard_3", "Afforded sets after 3 steps"), ("hunger_cum_3", "Hunger error over 3 steps")]
SPLITS = [("seen", "target seen"), ("only_smelled", "target only smelled"), ("touched", "target touched")]

plt.rcParams.update({"font.size": 10, "axes.edgecolor": MUTE, "axes.labelcolor": MUTE, "xtick.color": MUTE, "ytick.color": MUTE,
                     "axes.spines.top": False, "axes.spines.right": False, "figure.facecolor": SURFACE, "axes.facecolor": SURFACE})


def bar_panel(ax, rows, results, metric, title):
    shown = [(i, key, colour) for i, (_, key, colour) in enumerate(rows) if metric in results.get(key, {})]
    for i, key, colour in shown:
        entry = results[key][metric]
        ax.barh(i, entry["mean"], color=colour, height=0.7)
        if entry["n_seeds"] > 1:
            ax.plot([entry["seed_min"], entry["seed_max"]], [i, i], color=INK, lw=1.3)
        ax.text(max(entry["mean"], entry["seed_max"]), i, f" {entry['mean']:.4g}", va="center", fontsize=7.5, color=MUTE)
    ax.set_yticks(range(len(rows)))
    ax.set_yticklabels([label for label, _, _ in rows], fontsize=8.5)
    ax.invert_yaxis()
    ax.xaxis.set_major_locator(MaxNLocator(4))
    ax.grid(axis="x", color=GRID, lw=0.8)
    ax.set_axisbelow(True)
    ax.set_title(title, loc="left", fontsize=10, fontweight="bold", color=INK)
    if metric in ("auc_all", "jaccard_3") and shown:
        low = min(results[key][metric]["mean"] for _, key, _ in shown)
        ax.set_xlim(max(0.0, low - 0.1), 1.0)


def main():
    summary = json.load(open(f"{OUT}/results.json"))["summary"]
    figure, axes = plt.subplots(2, 4, figsize=(18, 8.4), sharey=True)
    for ax, (metric, title) in zip(axes.flat, PANELS):
        bar_panel(ax, ROWS, summary["all"]["rows"], metric, title)
    figure.text(0.01, 0.005, "Mean over the 15 validation creatures (trial 7 of a6_collect2); black line = range of the three seeds. "
                "v3/v4 read scenes from the old builder; every row is scored on the same labels.", fontsize=9, color=MUTE)
    figure.tight_layout(rect=(0, 0.02, 1, 1))
    figure.savefig(f"{OUT}/comparison.png", dpi=170)

    split_rows = [r for r in ROWS if r[1] in ("copy", "v3", "v4", "v5", "v6")]
    figure, axes = plt.subplots(len(SPLIT_PANELS), len(SPLITS), figsize=(15, 11), sharey=True)
    for r, (metric, title) in enumerate(SPLIT_PANELS):
        for c, (split, split_title) in enumerate(SPLITS):
            bar_panel(axes[r, c], split_rows, summary[split]["rows"], metric, f"{title}: {split_title}")
    figure.text(0.01, 0.005, "Mean over the 15 validation creatures (fewer where a creature has no such row); black line = seed range. "
                "The groups overlap (an object can be seen and touched).", fontsize=9, color=MUTE)
    figure.tight_layout(rect=(0, 0.02, 1, 1))
    figure.savefig(f"{OUT}/by_target_sense.png", dpi=150)
    print("ok")


if __name__ == "__main__":
    main()
