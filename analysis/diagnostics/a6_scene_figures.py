"""Figures of docs/reports/a6_scene_offline_report.md from the two results files of a6_scene_offline.py."""
import json

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np

OUT = "docs/reports/figures/a6_scene_offline"
v1 = json.load(open(f"{OUT}/results_v1.json"))
v2 = json.load(open(f"{OUT}/results_v2.json"))
INK, MUTE, GRID = "#0b0b0b", "#52514e", "#e3e2de"
COPY, V1, V2, TAB = "#8a8985", "#eb6834", "#2a78d6", "#1baf7a"
plt.rcParams.update({"font.size": 11, "axes.edgecolor": MUTE, "axes.labelcolor": MUTE, "xtick.color": MUTE, "ytick.color": MUTE,
                     "axes.spines.top": False, "axes.spines.right": False, "figure.facecolor": "#fcfcfb", "axes.facecolor": "#fcfcfb"})


def finish(ax, title):
    ax.set_title(title, loc="left", color=INK, fontsize=12, fontweight="bold")
    ax.grid(axis="x", color=GRID, lw=0.8)
    ax.set_axisbelow(True)


# ---- 1. one-step geometry by the action taken (target slot, true distance < 150)
acts = ["APPROACH", "AVOID", "WANDER", "OBSERVE", "SLEEP", "EAT"]
fig, axes = plt.subplots(1, 2, figsize=(11, 4.6), sharey=True)
for ax, (key_c, key_m, title, unit) in zip(axes, [("copy_mae", "model_mae", "Distance error of the target slot", "distance units"),
                                                   ("copy_ang", "model_ang", "Bearing error of the target slot", "degrees")]):
    y = np.arange(len(acts))
    c = [v2["geometry"][f"geom_target_{a}"][key_c] for a in acts]
    m1 = [v1["geometry"][f"geom_target_{a}"][key_m] for a in acts]
    m2 = [v2["geometry"][f"geom_target_{a}"][key_m] for a in acts]
    for off, vals, col in ((-0.27, c, COPY), (0, m1, V1), (0.27, m2, V2)):
        ax.barh(y + off, vals, height=0.24, color=col)
    for yy, (a, b, d) in enumerate(zip(c, m1, m2)):
        ax.text(max(a, b, d) + 0.15, yy, f"{d:.1f} vs {a:.1f}", va="center", fontsize=9, color=MUTE)
    ax.set_yticks(y, acts)
    ax.invert_yaxis()
    ax.set_xlabel(f"mean absolute error ({unit}), lower is better")
    finish(ax, title)
axes[1].set_xlim(0, 45)
axes[0].set_xlim(0, 9.5)
from matplotlib.patches import Patch
fig.legend(handles=[Patch(color=COPY, label="copy last state"), Patch(color=V1, label="model v1"), Patch(color=V2, label="model v2 (geometry loss standardised)")],
           loc="lower center", ncol=3, frameon=False)
fig.tight_layout(rect=(0, 0.07, 1, 1))
fig.savefig(f"{OUT}/geometry.png", dpi=200)
plt.close(fig)

# ---- 2. presence and the change of the drives
fig, axes = plt.subplots(1, 3, figsize=(13, 4.3))
ax = axes[0]
labs = ["any slot\n(1.27 M)", "target of an EAT\non food (6 161)"]
tab = [v2["presence"]["auc_table"], v2["presence"]["eat_food_auc_table"]]
mod = [v2["presence"]["auc_model"], v2["presence"]["eat_food_auc_model"]]
x = np.arange(2)
ax.bar(x - 0.18, tab, 0.34, color=TAB)
ax.bar(x + 0.18, mod, 0.34, color=V2)
for xx, (t_, m_) in enumerate(zip(tab, mod)):
    ax.text(xx - 0.18, t_ + 0.015, f"{t_:.2f}", ha="center", fontsize=10, color=MUTE)
    ax.text(xx + 0.18, m_ + 0.015, f"{m_:.2f}", ha="center", fontsize=10, color=MUTE)
ax.axhline(0.5, color=MUTE, lw=0.8, ls=":")
ax.set_xticks(x, labs)
ax.set_ylim(0.4, 1.05)
ax.set_ylabel("AUC of 'still a candidate next cycle'")
ax.grid(axis="y", color=GRID, lw=0.8); ax.set_axisbelow(True)
ax.set_title("Which objects stay", loc="left", color=INK, fontsize=12, fontweight="bold")
ax = axes[1]
cats = ["EAT\nhunger", "EAT\npain", "WANDER\ntedium", "OBSERVE\ntedium"]
plt.setp(axes[1].get_xticklabels(), fontsize=9)
get = lambda a, d, k: v2["dh_by_action"][a][d][k]
pairs = [("EAT", "hunger"), ("EAT", "pain"), ("WANDER", "tedium"), ("OBSERVE", "tedium")]
tabv = [get(a, d, "table_mae") for a, d in pairs]
modv = [get(a, d, "model_mae") for a, d in pairs]
x = np.arange(len(pairs))
ax.bar(x - 0.18, tabv, 0.34, color=TAB)
ax.bar(x + 0.18, modv, 0.34, color=V2)
for xx, (t_, m_) in enumerate(zip(tabv, modv)):
    ax.text(xx - 0.18, t_ * 1.02 + 0.0008, f"{t_:.4f}", ha="center", fontsize=8, color=MUTE, rotation=90, va="bottom")
    ax.text(xx + 0.18, m_ * 1.02 + 0.0008, f"{m_:.4f}", ha="center", fontsize=8, color=MUTE, rotation=90, va="bottom")
ax.set_xticks(x, [c.replace("OBSERVE", "OBS.").replace("WANDER", "WAND.") for c in cats], fontsize=9)
ax.set_ylim(0, 0.085)
ax.set_ylabel("mean absolute error of the change of a drive")
ax.grid(axis="y", color=GRID, lw=0.8); ax.set_axisbelow(True)
ax.set_title("What an act does to the drives", loc="left", color=INK, fontsize=12, fontweight="bold")
ax = axes[2]
ks = ["1", "2", "3"]
ja_c = [v2["rollout"][k]["jaccard_copy"] for k in ks]
ja_m = [v2["rollout"][k]["jaccard_model"] for k in ks]
ax.plot(ks, ja_m, color=V2, lw=2, marker="o", ms=7)
ax.plot(ks, ja_c, color=COPY, lw=2, marker="o", ms=7)
ax.annotate("model v2", (2, ja_m[2]), xytext=(8, -3), textcoords="offset points", color=V2, fontsize=10, ha="left")
ax.annotate("copy last state", (2, ja_c[2]), xytext=(8, -3), textcoords="offset points", color=MUTE, fontsize=10, ha="left")
ax.set_xlim(-0.3, 3.4)
ax.set_ylim(0.75, 0.95)
ax.set_xlabel("steps rolled out (with the actions actually taken)")
ax.set_ylabel("Jaccard of afforded (object, action) sets")
ax.grid(axis="y", color=GRID, lw=0.8); ax.set_axisbelow(True)
ax.set_title("Afforded actions vs the actual scene", loc="left", color=INK, fontsize=12, fontweight="bold")
fig.legend(handles=[Patch(color=TAB, label="mean table (train)"), Patch(color=V2, label="model v2"), Patch(color=COPY, label="copy last state")],
           loc="lower center", ncol=3, frameon=False)
fig.tight_layout(rect=(0, 0.07, 1, 1))
fig.savefig(f"{OUT}/presence_drives_affordances.png", dpi=200)
plt.close(fig)

# ---- 3. rollouts
fig, axes = plt.subplots(1, 3, figsize=(12.5, 3.9))
ks = ["1", "2", "3"]
for ax, (km, kc, title, ylab) in zip(axes, [("dist_mae_model", "dist_mae_copy", "Distance error of slots still present", "distance units"),
                                            ("ang_mae_model", "ang_mae_copy", "Bearing error of slots still present", "degrees"),
                                            ("alive_acc_model", "alive_acc_copy", "Right about which objects remain", "accuracy")]):
    ax.plot(ks, [v2["rollout"][k][kc] for k in ks], color=COPY, lw=2, marker="o", ms=7)
    ax.plot(ks, [v2["rollout"][k][km] for k in ks], color=V2, lw=2, marker="o", ms=7)
    ax.annotate("model v2", (2, v2["rollout"]["3"][km]), xytext=(8, -3), textcoords="offset points", color=V2, fontsize=10, ha="left")
    ax.annotate("copy", (2, v2["rollout"]["3"][kc]), xytext=(8, -3), textcoords="offset points", color=MUTE, fontsize=10, ha="left")
    ax.set_xlim(-0.3, 3.2)
    ax.set_xlabel("steps rolled out")
    ax.set_ylabel(ylab)
    ax.grid(axis="y", color=GRID, lw=0.8); ax.set_axisbelow(True)
    ax.set_title(title, loc="left", color=INK, fontsize=12, fontweight="bold")
fig.tight_layout()
fig.savefig(f"{OUT}/rollouts.png", dpi=200)
plt.close(fig)
print("ok")
