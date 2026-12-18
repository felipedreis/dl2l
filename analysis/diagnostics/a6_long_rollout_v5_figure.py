"""Figure of docs/reports/a6_long_rollout_v5_report.md from the results of analysis/diagnostics/a6_long_rollout_v5.py.
Run: PYTHONPATH=. ml/.venv/bin/python -m analysis.diagnostics.a6_long_rollout_v5_figure"""
import json

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt

RESULTS = "docs/reports/figures/a6_long_rollout_v5/results.json"
OUT = "docs/reports/figures/a6_long_rollout_v5/long_rollout.png"
STEPS = [1, 2, 3, 5, 8, 10, 12, 15]
# dataviz reference palette, categorical slots in fixed order; baselines in neutral inks
COLORS = {"v5": "#2a78d6", "v6": "#eb6834", "v3": "#1baf7a", "v4": "#6250d6", "copy": "#8a8a85", "constant_step": "#4a4a46"}
LABELS = {"v5": "v5", "v6": "v6", "v3": "v3 (old scenes)", "v4": "v4 (old scenes)", "copy": "nothing changes", "constant_step": "constant step"}
INK, MUTED = "#2b2b29", "#8a8a85"
LABEL_SHIFT = {"v4": 7, "v3": -7, "v5": 7, "v6": -7}   # points, so the end labels of close lines do not overlap


def main():
    results = json.load(open(RESULTS))
    rows = results["rows"]
    figure, (left, right) = plt.subplots(1, 2, figsize=(12, 4.8), gridspec_kw={"width_ratios": [1.35, 1]})
    for name in ("copy", "constant_step", "v3", "v4", "v5", "v6"):
        means = [rows[name][f"dist_{j}"]["mean"] for j in STEPS]
        lows = [rows[name][f"dist_{j}"]["seed_min"] for j in STEPS]
        highs = [rows[name][f"dist_{j}"]["seed_max"] for j in STEPS]
        dashed = name in ("copy", "constant_step")
        left.plot(STEPS, means, color=COLORS[name], lw=2, ls="--" if dashed else "-", marker="o", ms=4)
        if not dashed:
            left.fill_between(STEPS, lows, highs, color=COLORS[name], alpha=0.18, lw=0)
        left.annotate(LABELS[name], (STEPS[-1], means[-1]), xytext=(6, LABEL_SHIFT.get(name, 0)), textcoords="offset points", va="center", fontsize=9, color=INK)
    left.set_xlabel("steps rolled (APPROACH)")
    left.set_ylabel("target distance error (units)")
    left.set_title("Distance error on runs of 10+ APPROACH\n(mean over creatures; band = seed range)", fontsize=10, color=INK, loc="left")
    left.set_xlim(0.5, 19.5)
    left.set_xticks(STEPS)

    metrics = [("contact_within_3", "contact within 3 steps\nof the real one"), ("contact_early_before_5", "contact predicted\nbefore step 5"),
               ("target_gone_at_end", "target lost by\nthe real contact step"), ("mid_agree", "still-there agrees\n(runs of 3-9)")]
    models = ["v3", "v4", "v5", "v6"]
    for position, (metric, _) in enumerate(metrics):
        for offset, name in enumerate(models):
            cell = rows[name][metric]
            y = position + (offset - 1.5) * 0.17
            right.plot([cell["seed_min"], cell["seed_max"]], [y, y], color=COLORS[name], lw=2, solid_capstyle="round")
            right.plot(cell["mean"], y, "o", color=COLORS[name], ms=8, mec="white", mew=1.5, label=LABELS[name] if position == 0 else None)
    always_present = rows["v5"]["mid_real_present"]["mean"]
    right.plot([always_present, always_present], [2.6, 3.4], color=MUTED, lw=1.5, ls=":")
    right.annotate("'always still there'", (always_present, 2.6), xytext=(-4, -2), textcoords="offset points", ha="right", va="bottom", fontsize=8, color=MUTED)
    right.set_yticks(range(len(metrics)))
    right.set_yticklabels([label for _, label in metrics], fontsize=9)
    right.invert_yaxis()
    right.set_xlim(-0.02, 1.02)
    right.set_xlabel("share of rolls (mean over creatures; line = seed range)")
    right.set_title("Contact and target loss", fontsize=10, color=INK, loc="left")
    right.legend(frameon=False, fontsize=9, loc="center", bbox_to_anchor=(0.55, 0.42))
    for axis in (left, right):
        axis.spines[["top", "right"]].set_visible(False)
        axis.spines[["left", "bottom"]].set_color(MUTED)
        axis.tick_params(colors=INK, labelsize=9)
        axis.grid(axis="x" if axis is right else "y", color="#e4e3df", lw=0.8)
        axis.set_axisbelow(True)
    figure.tight_layout()
    figure.savefig(OUT, dpi=150)
    print("written", OUT)


if __name__ == "__main__":
    main()
