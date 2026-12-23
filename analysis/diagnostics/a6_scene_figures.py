"""Figures of docs/reports/a6_scene_offline_report.md from results_v2.json (no history input) and results_v3.json (with the previous act and the last change of the drives)."""
import json

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
from matplotlib.patches import Patch

OUT = "docs/reports/figures/a6_scene_offline"
v2 = json.load(open(f"{OUT}/results_v2.json"))
v3 = json.load(open(f"{OUT}/results_v3.json"))
INK, MUTE, GRID = "#0b0b0b", "#52514e", "#e3e2de"
COPY, V2, V3, TAB = "#8a8985", "#eb6834", "#2a78d6", "#1baf7a"
plt.rcParams.update({"font.size": 11, "axes.edgecolor": MUTE, "axes.labelcolor": MUTE, "xtick.color": MUTE, "ytick.color": MUTE,
                     "axes.spines.top": False, "axes.spines.right": False, "figure.facecolor": "#fcfcfb", "axes.facecolor": "#fcfcfb"})
LEG = [Patch(color=COPY, label="copy last state"), Patch(color=TAB, label="mean table (train)"), Patch(color=V2, label="model without history"),
       Patch(color=V3, label="model with history")]


def title(ax, s):
    ax.set_title(s, loc="left", color=INK, fontsize=12, fontweight="bold")


def grid(ax, axis="y"):
    ax.grid(axis=axis, color=GRID, lw=0.8)
    ax.set_axisbelow(True)


# ---- 1. one-step geometry by the action taken
acts = ["APPROACH", "AVOID", "WANDER", "OBSERVE", "SLEEP", "EAT"]
fig, axes = plt.subplots(1, 2, figsize=(11, 4.6), sharey=True)
for ax, (kc, km, ttl, unit, xmax) in zip(axes, [("copy_mae", "model_mae", "Distance error of the target slot", "distance units", 9.5),
                                                 ("copy_ang", "model_ang", "Bearing error of the target slot", "degrees", 45)]):
    y = np.arange(len(acts))
    for off, src, key, col in ((-0.27, v3, kc, COPY), (0, v2, km, V2), (0.27, v3, km, V3)):
        ax.barh(y + off, [src["geometry"][f"geom_target_{a}"][key] for a in acts], height=0.24, color=col)
    for yy, a in enumerate(acts):
        g3 = v3["geometry"][f"geom_target_{a}"]
        ax.text(max(g3[kc], g3[km], v2["geometry"][f"geom_target_{a}"][km]) + 0.01 * xmax, yy, f"{g3[km]:.1f} vs {g3[kc]:.1f}", va="center", fontsize=9, color=MUTE)
    ax.set_yticks(y, acts)
    ax.invert_yaxis()
    ax.set_xlim(0, xmax)
    ax.set_xlabel(f"mean absolute error ({unit}), lower is better")
    grid(ax, "x"); title(ax, ttl)
fig.legend(handles=[LEG[0], LEG[2], LEG[3]], loc="lower center", ncol=3, frameon=False)
fig.tight_layout(rect=(0, 0.07, 1, 1))
fig.savefig(f"{OUT}/geometry.png", dpi=200)
plt.close(fig)

# ---- 2. presence, the drives after an act, afforded actions
fig, axes = plt.subplots(1, 3, figsize=(13.5, 4.6))
ax = axes[0]
labs = ["any slot\n(1.27 M)", "target of an EAT\non food (6 161)"]
vals = [[v2["presence"]["auc_table"], v2["presence"]["eat_food_auc_table"]], [v2["presence"]["auc_model"], v2["presence"]["eat_food_auc_model"]],
        [v3["presence"]["auc_model"], v3["presence"]["eat_food_auc_model"]]]
x = np.arange(2)
for off, v, col in ((-0.27, vals[0], TAB), (0, vals[1], V2), (0.27, vals[2], V3)):
    ax.bar(x + off, v, 0.25, color=col)
    for xx, val in zip(x + off, v):
        ax.text(xx, val + 0.012, f"{val:.2f}", ha="center", fontsize=9, color=MUTE)
ax.axhline(0.5, color=MUTE, lw=0.8, ls=":")
ax.set_xticks(x, labs); ax.set_ylim(0.4, 1.06)
ax.set_ylabel("AUC of 'still a candidate next cycle'")
grid(ax); title(ax, "Which objects stay")
ax = axes[1]
keys = [("after_SLEEP_sleep", "after SLEEP\nsleep drive"), ("after_EAT_hunger", "after EAT\nhunger"), ("after_EAT_pain", "after EAT\npain"), ("after_ESCAPE_pain", "after ESCAPE\npain")]
x = np.arange(len(keys))
for off, src, key, col in ((-0.3, v3, "copy_mae", COPY), (-0.1, v3, "table_mae", TAB), (0.1, v2, "model_mae", V2), (0.3, v3, "model_mae", V3)):
    vv = [src["dh_after"][k][key] for k, _ in keys]
    ax.bar(x + off, vv, 0.19, color=col)
    for xx, val in zip(x + off, vv):
        ax.text(xx, val + 0.0012, f"{val:.4f}", ha="center", fontsize=6.5, color=MUTE, rotation=90, va="bottom")
ax.set_xticks(x, [l for _, l in keys], fontsize=9); ax.set_ylim(0, 0.085)
ax.set_ylabel("mean absolute error of the change of that drive")
grid(ax); title(ax, "The drives right after an act")
ax = axes[2]
ks = ["1", "2", "3"]
ax.plot(ks, [v3["rollout"][k]["jaccard_copy"] for k in ks], color=COPY, lw=2, marker="o", ms=7)
ax.plot(ks, [v2["rollout"][k]["jaccard_model"] for k in ks], color=V2, lw=2, marker="o", ms=7)
ax.plot(ks, [v3["rollout"][k]["jaccard_model"] for k in ks], color=V3, lw=2, marker="o", ms=7)
for lab, col, val, dy in (("with history", V3, v3["rollout"]["3"]["jaccard_model"], 6), ("without", V2, v2["rollout"]["3"]["jaccard_model"], -14), ("copy", MUTE, v3["rollout"]["3"]["jaccard_copy"], -3)):
    ax.annotate(lab, (2, val), xytext=(8, dy), textcoords="offset points", color=col, fontsize=10, ha="left")
ax.set_xlim(-0.3, 3.5); ax.set_ylim(0.78, 0.94)
ax.set_xlabel("steps rolled out"); ax.set_ylabel("Jaccard of afforded (object, action) sets")
grid(ax); title(ax, "Afforded actions vs the actual scene")
fig.legend(handles=LEG, loc="lower center", ncol=4, frameon=False)
fig.tight_layout(rect=(0, 0.07, 1, 1))
fig.savefig(f"{OUT}/presence_drives_affordances.png", dpi=200)
plt.close(fig)

# ---- 3. rollouts
fig, axes = plt.subplots(1, 3, figsize=(12.5, 3.9))
for ax, (km, kc, ttl, ylab) in zip(axes, [("dist_mae_model", "dist_mae_copy", "Distance error of slots still present", "distance units"),
                                          ("ang_mae_model", "ang_mae_copy", "Bearing error of slots still present", "degrees"),
                                          ("alive_acc_model", "alive_acc_copy", "Right about which objects remain", "accuracy")]):
    ax.plot(ks, [v3["rollout"][k][kc] for k in ks], color=COPY, lw=2, marker="o", ms=7)
    ax.plot(ks, [v2["rollout"][k][km] for k in ks], color=V2, lw=2, marker="o", ms=7)
    ax.plot(ks, [v3["rollout"][k][km] for k in ks], color=V3, lw=2, marker="o", ms=7)
    ends = sorted([(v3["rollout"]["3"][kc], "copy", MUTE), (v2["rollout"]["3"][km], "without", V2), (v3["rollout"]["3"][km], "with history", V3)])
    span = max(e[0] for e in ends) - min(e[0] for e in ends)
    last = None
    for val, lab, col in ends:
        y = val if last is None or val - last > 0.09 * span else last + 0.09 * span
        ax.annotate(lab, (2, y), xytext=(8, -3), textcoords="offset points", color=col, fontsize=9.5, ha="left")
        last = y
    ax.set_xlim(-0.3, 3.3)
    ax.set_xlabel("steps rolled out"); ax.set_ylabel(ylab)
    grid(ax); title(ax, ttl)
fig.tight_layout()
fig.savefig(f"{OUT}/rollouts.png", dpi=200)
plt.close(fig)
print("ok")
