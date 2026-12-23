"""Figure of docs/reports/a6_far_near_report.md from docs/reports/figures/a6_far_near/results.json."""
import json

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np

OUT = "docs/reports/figures/a6_far_near"
d = json.load(open(f"{OUT}/results.json"))["kinds"]
INK, MUTE, GRID = "#0b0b0b", "#52514e", "#e3e2de"
COPY, V2, V3, TAB = "#8a8985", "#eb6834", "#2a78d6", "#1baf7a"
plt.rcParams.update({"font.size": 11, "axes.edgecolor": MUTE, "axes.labelcolor": MUTE, "xtick.color": MUTE, "ytick.color": MUTE, "axes.spines.top": False,
                     "axes.spines.right": False, "figure.facecolor": "#fcfcfb", "axes.facecolor": "#fcfcfb"})
groups = [("different type, the more nutritious one is nearer", "The better apple is nearer"),
          ("different type, the more nutritious one is farther", "The better apple is farther"),
          ("all pairs", "All pairs (including same type)")]
series = [("Model value", "model", V3), ("Nearer object", "nearer", COPY), ("Most nutritious type", "type_first", TAB), ("Hand formula", "hand", V2)]
fig, ax = plt.subplots(figsize=(10.5, 4.6))
x = np.arange(len(groups))
w = 0.2
for k, (lab, key, col) in enumerate(series):
    vals = [100 * d[g][key] for g, _ in groups]
    ax.bar(x + (k - 1.5) * w, vals, w, color=col, label=lab)
    for xx, v in zip(x + (k - 1.5) * w, vals):
        ax.text(xx, v + 1, f"{v:.0f}", ha="center", fontsize=9, color=MUTE)
ax.set_xticks(x, [f"{l}\n(n = {d[g]['n']:,})" for g, l in groups])
ax.set_ylim(0, 105)
ax.set_ylabel("agrees with the creature (% of pairs)")
ax.grid(axis="y", color=GRID, lw=0.8); ax.set_axisbelow(True)
ax.set_title("Two food objects in view: which one does each rule pick?", loc="left", color=INK, fontsize=12, fontweight="bold")
ax.legend(frameon=False, ncol=4, loc="lower center", bbox_to_anchor=(0.5, -0.32), fontsize=10)
fig.tight_layout()
fig.savefig(f"{OUT}/far_near.png", dpi=200)
print("ok")
