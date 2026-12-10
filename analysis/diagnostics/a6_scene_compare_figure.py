"""Figure of docs/reports/a6_scene_comparison_report.md from docs/reports/figures/a6_scene_compare/results.json (rows labelled directly; whiskers = seed range)."""
import json

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np

OUT = "docs/reports/figures/a6_scene_compare"
d = json.load(open(f"{OUT}/results.json"))["rows"]
INK, MUTE, GRID = "#0b0b0b", "#52514e", "#e3e2de"
GREY, BLUE, AQUA, ORANGE = "#8a8985", "#2a78d6", "#1baf7a", "#eb6834"
plt.rcParams.update({"font.size": 10, "axes.edgecolor": MUTE, "axes.labelcolor": MUTE, "xtick.color": MUTE, "ytick.color": MUTE, "axes.spines.top": False,
                     "axes.spines.right": False, "figure.facecolor": "#fcfcfb", "axes.facecolor": "#fcfcfb"})
rows = [("nothing changes", "copy", GREY), ("table", "table", GREY), ("cycle rule (hunger only)", "phase_rule", GREY), ("gradient boosting (reference)", "gbm", ORANGE),
        ("v2: no history", "v2", BLUE), ("v3", "v3", BLUE), ("v3 without other-objects context", "v3_noctx", BLUE), ("v3 + cycle phase", "v3_phase", AQUA), ("v4: 24-cycle window", "v4", BLUE)]
panels = [("hunger_steps_caught", "Hunger steps caught (higher = better)"), ("hunger_routine_mae", "Hunger error on non-eating cycles"),
          ("sleep_after_SLEEP_mae", "Sleep drive after a SLEEP"), ("tedium_WANDER_mae", "Tedium on WANDER"),
          ("hunger_cum_3", "Hunger error over 3 steps"), ("auc_all", "Does the object stay? (AUC, higher = better)"),
          ("dist_other", "Distance error of the other objects"), ("jaccard_3", "Afforded sets after 3 steps (higher = better)")]
fig, axes = plt.subplots(2, 4, figsize=(17, 8.2), sharey=True)
for ax, (key, ttl) in zip(axes.flat, panels):
    shown = [(i, lab, k, col) for i, (lab, k, col) in enumerate(rows) if key in d.get(k, {})]
    for i, lab, k, col in shown:
        e = d[k][key]
        ax.barh(i, e["mean"], color=col, height=0.7)
        if e["n_seeds"] > 1:
            ax.plot([e["seed_min"], e["seed_max"]], [i, i], color=INK, lw=1.3)
        ax.text(e["mean"], i, f" {e['mean']:.4g}", va="center", fontsize=7.5, color=MUTE)
    ax.set_yticks(range(len(rows)))
    ax.set_yticklabels([lab for lab, _, _ in rows], fontsize=8.5)
    ax.invert_yaxis()
    ax.grid(axis="x", color=GRID, lw=0.8); ax.set_axisbelow(True)
    ax.set_title(ttl, loc="left", fontsize=10, fontweight="bold", color=INK)
    lo = min(d[k][key]["mean"] for _, _, k, _ in shown)
    if key in ("auc_all", "jaccard_3"):
        ax.set_xlim(max(0.5, lo * 0.9 if lo > 0.6 else 0.55), 1.0 if key == "auc_all" else 0.9)
fig.text(0.01, 0.005, "Mean over the 15 validation creatures; black line = range of the three seeds (v3, v2, v3_noctx, v3_phase, v4). Table and cycle rule have no seeds.", fontsize=9, color=MUTE)
fig.tight_layout(rect=(0, 0.02, 1, 1))
fig.savefig(f"{OUT}/comparison.png", dpi=170)
print("ok")
