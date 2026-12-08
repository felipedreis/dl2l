"""Figure of docs/reports/a6_far_object_report.md from docs/reports/figures/a6_far_object/results.json."""
import json

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np

OUT = "docs/reports/figures/a6_far_object"
d = json.load(open(f"{OUT}/results.json"))
INK, MUTE, GRID = "#0b0b0b", "#52514e", "#e3e2de"
COPY, V2, V3, TAB = "#8a8985", "#eb6834", "#2a78d6", "#1baf7a"
plt.rcParams.update({"font.size": 11, "axes.edgecolor": MUTE, "axes.labelcolor": MUTE, "xtick.color": MUTE, "ytick.color": MUTE, "axes.spines.top": False,
                     "axes.spines.right": False, "figure.facecolor": "#fcfcfb", "axes.facecolor": "#fcfcfb"})
fig, axes = plt.subplots(1, 2, figsize=(12.5, 4.6), gridspec_kw={"width_ratios": [1.15, 1]})
ax = axes[0]
bins = [("30-60", "distance 30-60"), ("60-100", "distance 60-100")]
series = [("Model, APPROACH rolled until contact", "model_steps_median", V3), ("Distance / constant step (2.7)", "baseline_steps_median", COPY),
          ("Creature: APPROACH decisions it took", "real_steps_median", V2), ("Creature: cycles it took (all acts)", "real_cycles_median", TAB)]
x = np.arange(len(bins))
w = 0.2
for k, (lab, key, col) in enumerate(series):
    vals = [d["B"][f"distance_{b}"][key] for b, _ in bins]
    ax.bar(x + (k - 1.5) * w, vals, w, color=col, label=lab)
    for xx, v in zip(x + (k - 1.5) * w, vals):
        ax.text(xx, v + 0.5, f"{v:.0f}", ha="center", fontsize=9, color=MUTE)
ax.set_xticks(x, [f"{l}\n(n = {d['B'][f'distance_{b}']['n']:,})" for b, l in bins])
ax.set_ylabel("median number of steps (cycles) to contact")
ax.grid(axis="y", color=GRID, lw=0.8); ax.set_axisbelow(True)
ax.set_title("From an APPROACH at a distance to contact", loc="left", color=INK, fontsize=12, fontweight="bold")
ax.legend(frameon=False, fontsize=9, loc="upper left")
ax = axes[1]
A = d["A_runs"]
js = sorted(int(j) for j in A)
real = [A[str(j)]["mean_real_reduction"] for j in js]
mod = [A[str(j)]["mean_pred_reduction"] for j in js]
ax.plot(js, real, color=INK, lw=2, marker="o", ms=7)
ax.plot(js, mod, color=V3, lw=2, marker="o", ms=7)
ax.plot(js, [j * d["constant_step"] for j in js], color=COPY, lw=2, marker="o", ms=7)
ax.annotate("creature (real)", (js[-1], real[-1]), xytext=(-8, 8), textcoords="offset points", color=INK, fontsize=10, ha="right")
ax.annotate("model", (js[-1], mod[-1]), xytext=(8, -12), textcoords="offset points", color=V3, fontsize=10, ha="left")
ax.annotate("constant step", (js[-1], js[-1] * d["constant_step"]), xytext=(-8, -4), textcoords="offset points", color=MUTE, fontsize=10, ha="right", va="top")
ax.set_xticks(js)
ax.set_xlabel("consecutive APPROACH steps on the same target")
ax.set_ylabel("mean reduction of the distance")
ax.grid(axis="y", color=GRID, lw=0.8); ax.set_axisbelow(True)
ax.set_title(f"Real runs of APPROACH (only {A['1']['n']} start a run of 4 or more)", loc="left", color=INK, fontsize=12, fontweight="bold")
fig.tight_layout()
fig.savefig(f"{OUT}/far_object.png", dpi=200)
print("ok")
