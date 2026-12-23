"""Figure of docs/reports/a6_tedium_report.md from docs/reports/figures/a6_tedium/diagnosis.json."""
import json

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np

OUT = "docs/reports/figures/a6_tedium"
d = json.load(open(f"{OUT}/diagnosis.json"))
INK, MUTE, GRID = "#0b0b0b", "#52514e", "#e3e2de"
GREY, BLUE, AQUA, ORANGE = "#8a8985", "#2a78d6", "#1baf7a", "#eb6834"
plt.rcParams.update({"font.size": 11, "axes.edgecolor": MUTE, "axes.labelcolor": MUTE, "xtick.color": MUTE, "ytick.color": MUTE, "axes.spines.top": False,
                     "axes.spines.right": False, "figure.facecolor": "#fcfcfb", "axes.facecolor": "#fcfcfb"})
fig, axes = plt.subplots(1, 2, figsize=(12.5, 4.7), gridspec_kw={"width_ratios": [1.1, 1]})
ax = axes[0]
c = d["curve"]
g = np.array(c["grid"])
ax.plot(g, c["truth"], color=INK, lw=2.2, marker="o", ms=4)
ax.plot(g, c["v3"], color=BLUE, lw=2, marker="o", ms=4)
ax.plot(g, c["v4"], color=ORANGE, lw=2, marker="o", ms=4)
ax.axvline(0.18, color=GREY, lw=1, ls=":")
ax.text(0.182, -0.0485, "floor 0.18", color=MUTE, fontsize=9)
ax.annotate("the simulator: 0 up to the floor,\nthen a ramp, -0.05 from 0.23", (0.215, -0.030), xytext=(0.245, -0.012), color=INK, fontsize=9.5, arrowprops=dict(arrowstyle="-", color=GREY))
ax.annotate("v3: a smooth bend,\nstarts too early, ends too late", (0.16, -0.0105), xytext=(0.105, -0.032), color=BLUE, fontsize=9.5, arrowprops=dict(arrowstyle="-", color=BLUE))
ax.annotate("v4: ignores the level\n(reads the history instead)", (0.12, -0.048), xytext=(0.255, -0.038), color=ORANGE, fontsize=9.5, arrowprops=dict(arrowstyle="-", color=ORANGE))
ax.set_xlabel("tedium level of the creature (everything else unchanged)")
ax.set_ylabel("forecast of the tedium change when it WANDERs")
ax.grid(color=GRID, lw=0.8); ax.set_axisbelow(True)
ax.set_title("What the models forecast as only the tedium level varies", loc="left", color=INK, fontsize=12, fontweight="bold")
ax = axes[1]
bins = d["bins"]
x = np.arange(len(bins))
for off, key, col in ((-0.27, "gbm", GREY), (0, "v3", BLUE), (0.27, "v4", ORANGE)):
    vals = [b["mae"][key] * 1000 for b in bins]
    ax.bar(x + off, vals, 0.25, color=col)
    for xx, v in zip(x + off, vals):
        ax.text(xx, v + 0.03, f"{v:.2f}", ha="center", fontsize=8, color=MUTE)
ax.set_xticks(x, [f"{b['lo']:g} to {b['hi']:g}\n{100 * b['n'] / sum(q['n'] for q in bins):.0f}% of rows" for b in bins], fontsize=9)
ax.set_xlabel("tedium level (the floor is 0.18)")
ax.set_ylabel("mean absolute error of the tedium forecast (x 1000)")
ax.grid(axis="y", color=GRID, lw=0.8); ax.set_axisbelow(True)
ax.set_title("Where the errors are, by tedium level", loc="left", color=INK, fontsize=12, fontweight="bold")
ax.text(0.99, 0.97, "gradient boosting", color=GREY, ha="right", va="top", transform=ax.transAxes, fontsize=10)
ax.text(0.99, 0.91, "v3", color=BLUE, ha="right", va="top", transform=ax.transAxes, fontsize=10)
ax.text(0.99, 0.85, "v4", color=ORANGE, ha="right", va="top", transform=ax.transAxes, fontsize=10)
fig.tight_layout()
fig.savefig(f"{OUT}/tedium.png", dpi=200)
print("ok")
