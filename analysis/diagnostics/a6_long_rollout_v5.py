"""Long rollouts of the scene models v5 and v6 (v3 and v4 as reference rows) on runs of consecutive APPROACH from the approach-commitment
run a6_approach (docs/experiments/a6_long_rollout_v5_recipe.md). Descriptive only: models against two baselines, per seed and per creature,
paired intervals, no pass/fail rule.

Data are read from the main checkout (read only). a6_collect2 is read only for its train trials 1-6 (the constant-step baseline); its
trial 8 is never read.

Run: PYTHONPATH=. ml/.venv/bin/python -m analysis.diagnostics.a6_long_rollout_v5 [--json docs/reports/figures/a6_long_rollout_v5/results.json]"""
import argparse
import json
import os
import time

import numpy as np
import torch

import ml.scene.model as M
from analysis.diagnostics.a6_scene_compare import bootstrap_diff, per_creature
from analysis.diagnostics.a6_scene_v5_compare import batch_flags, check_same_rows_and_slots, scene_features
from ml.scene import data as D
from ml.scene.data_objects import build_trial_objects, trial_tag
from ml.scene.model import push_history, to_batch
from ml.scene.model_objects import build_objects
from ml.scene.model_variants import build

MAIN = "/Users/felipeduarte/IdeaProjects/dl2l/ml"
APPROACH_DATA = f"{MAIN}/data_a6_approach"
COLLECT2 = f"{MAIN}/data_a6_collect2"
CHECKPOINTS = f"{MAIN}/checkpoints"
DENSITIES = ("dense", "mid", "sparse")
APPROACH_TRIALS = range(1, 9)
COLLECT2_TRAIN_TRIALS = range(1, 7)
ROWS = {
    "v5": [f"{CHECKPOINTS}/a6_scene_v5_s{s}/scene_model.pt" for s in range(3)],
    "v6": [f"{CHECKPOINTS}/a6_scene_v6_s{s}/scene_model.pt" for s in range(3)],
    "v3": [f"{CHECKPOINTS}/a6_scene_v3/scene_model.pt", f"{CHECKPOINTS}/a6_scene_v3_seed1/scene_model.pt", f"{CHECKPOINTS}/a6_scene_v3_seed2/scene_model.pt"],
    "v4": [f"{CHECKPOINTS}/a6_scene_v4/scene_model.pt", f"{CHECKPOINTS}/a6_scene_v4_seed1/scene_model.pt", f"{CHECKPOINTS}/a6_cmp/v4_s2/scene_model.pt"],
}
NEW_REPRESENTATION = {"v5", "v6"}
APPROACH = D.ACTIONS.index("APPROACH")
STEPS = [1, 2, 3, 5, 8, 10, 12, 15]
LONG_MIN = 10
MID_RANGE = (3, 9)
MID_MIN_START_DISTANCE = 20.0
FAR_FOR_CONSTANT_STEP = 30.0
LONG_HORIZON = 47
NO_CONTACT = LONG_HORIZON + 1
MID_HORIZON = 9
CONTACT_WINDOW = 3            # "within 3 steps of the real one" (pilot recipe)
EARLY_CONTACT_BEFORE = 5      # "before step 5" (pilot recipe)
CONTRASTS = [("v6", "v5"), ("v5", "constant_step"), ("v6", "constant_step"), ("v5", "copy"), ("v6", "copy"), ("v3", "v5"), ("v4", "v6")]
ROW_ARRAYS = ("typ", "mask", "key", "dist", "sin", "cos", "contact", "n_present", "n_dist", "n_sin", "n_cos", "n_contact", "action", "h", "dh",
              "prev_action", "prev_dh", "hist_action", "hist_dh", "tkey", "sees", "smells", "touches")


def constant_step() -> tuple[float, int]:
    """Mean one-step reduction of the target's distance on APPROACH rows of a6_collect2 train trials 1-6 (target in slot 0, present next,
    farther than 30 units)."""
    total, count = 0.0, 0
    for density in DENSITIES:
        for trial in COLLECT2_TRAIN_TRIALS:
            d = build_trial_objects(COLLECT2, density, trial, window=0)
            rows = ((d["action"] == APPROACH) & d["mask"][:, 0] & (d["key"][:, 0] == d["tkey"]) & d["n_present"][:, 0]
                    & (d["dist"][:, 0] > FAR_FOR_CONSTANT_STEP))
            total += float((d["dist"][rows, 0] - d["n_dist"][rows, 0]).astype(np.float64).sum())
            count += int(rows.sum())
    return total / count, count


def runs_of(d):
    """Start index and length of every run of consecutive APPROACH transitions of one creature on the same target (target in slot 0)."""
    on_target = (d["action"] == APPROACH) & d["mask"][:, 0] & (d["key"][:, 0] == d["tkey"])
    follows = np.zeros(len(on_target), bool)
    follows[1:] = (on_target[1:] & on_target[:-1] & (d["creature"][1:] == d["creature"][:-1]) & (d["cycle"][1:] == d["cycle"][:-1] + 1)
                   & (d["tkey"][1:] == d["tkey"][:-1]))
    starts = np.nonzero(on_target & ~follows)[0]
    run_of_row = np.cumsum(on_target & ~follows) - 1
    lengths = np.bincount(run_of_row[on_target], minlength=len(starts))
    return starts, lengths


def subset(d, rows):
    return {k: d[k][rows] for k in ROW_ARRAYS if k in d}


def end_reason(d, last_rows, lengths):
    present, contact = d["n_present"][last_rows, 0], d["n_contact"][last_rows, 0]
    return np.select([present & contact, ~present, lengths >= 40], ["contact", "target left", "maximum"], "other")


def collect_rows():
    """Per trial: build both representations, check they agree, keep the start rows of long and medium runs and their truth."""
    parts = {"long_new": [], "long_old": [], "mid_new": [], "mid_old": [], "long": [], "mid": []}
    creature_ids = {}
    for density in DENSITIES:
        for trial in APPROACH_TRIALS:
            new = build_trial_objects(APPROACH_DATA, density, trial, window=24)
            old = D.build_trial(APPROACH_DATA, density, trial, window=24)
            old["trial_id"] = new["trial_id"]
            check_same_rows_and_slots(old, new)
            starts, lengths = runs_of(new)
            creature = np.array([creature_ids.setdefault((trial_tag(density, trial), c), len(creature_ids)) for c in new["creature"][starts]])
            is_long = lengths >= LONG_MIN
            long_starts, long_lengths = starts[is_long], lengths[is_long]
            real_distance = np.full((len(long_starts), LONG_HORIZON + 1), np.nan, np.float32)
            for j in range(LONG_HORIZON + 1):
                inside = long_lengths > j
                real_distance[inside, j] = new["dist"][long_starts[inside] + j, 0]
            parts["long"].append(dict(creature=creature[is_long], length=long_lengths, real_distance=real_distance,
                                      end=end_reason(new, long_starts + long_lengths - 1, long_lengths), density=np.full(len(long_starts), density)))
            is_mid = (lengths >= MID_RANGE[0]) & (lengths <= MID_RANGE[1]) & (new["dist"][starts, 0] > MID_MIN_START_DISTANCE)
            mid_starts, mid_lengths = starts[is_mid], lengths[is_mid]
            parts["mid"].append(dict(creature=creature[is_mid], length=mid_lengths, real_present=new["n_present"][mid_starts + mid_lengths - 1, 0]))
            parts["long_new"].append(subset(new, long_starts))
            parts["long_old"].append(subset(old, long_starts))
            parts["mid_new"].append(subset(new, mid_starts))
            parts["mid_old"].append(subset(old, mid_starts))
            print(f"  {density} trial {trial}: {len(new['action']):,} transitions, long runs {len(long_starts):,}, medium runs {len(mid_starts):,}", flush=True)
    joined = {name: D.concat(chunks) for name, chunks in parts.items()}
    return joined, len(creature_ids)


def roll(model, inputs, device, model_is_new, horizon):
    """Roll APPROACH on slot 0 for `horizon` steps with the model's own scene fed back. Returns, for the target: distance, contact, still
    there [rows, horizon]."""
    count = len(inputs["action"])
    distance_out, contact_out, alive_out = (np.zeros((count, horizon), np.float32), np.zeros((count, horizon), bool), np.zeros((count, horizon), bool))
    for start in range(0, count, 8192):
        idx = np.arange(start, min(start + 8192, count))
        b = to_batch(inputs, idx, device)
        typ = b["typ"]
        dist, sin, cos, contact, alive, h = b["dist"].clone(), b["sin"].clone(), b["cos"].clone(), b["contact"].clone(), b["mask"].clone(), b["h"].clone()
        flags = batch_flags(inputs, idx, device)
        is_self = typ == D.SELF
        slot0 = torch.zeros_like(alive)
        slot0[:, 0] = True
        prev_action, prev_dh = b["prev_action"].clone(), b["prev_dh"].clone()
        action = torch.full((len(idx),), APPROACH, device=device)
        for j in range(horizon):
            features = scene_features(model_is_new, typ, dist, sin, cos, contact, flags, alive)
            with torch.no_grad():
                out = model(features, alive, slot0 & alive, action, h, prev_action, prev_dh)
            dist = torch.where(is_self, dist, (dist + D.VISION * out["geo"][..., 0]).clamp(min=0))
            sin = torch.where(is_self, sin, sin + out["geo"][..., 1])
            cos = torch.where(is_self, cos, cos + out["geo"][..., 2])
            norm = torch.sqrt(sin ** 2 + cos ** 2).clamp(min=1e-6)
            sin, cos = torch.where(is_self, sin, sin / norm), torch.where(is_self, cos, cos / norm)
            contact = torch.where(is_self, contact, torch.sigmoid(out["contact"]) > 0.5)
            alive = alive & (is_self | (torch.sigmoid(out["present"]) > 0.5))
            h = h + out["dh"]
            prev_action, prev_dh = push_history(prev_action, prev_dh, action, out["dh"])
            distance_out[idx, j] = dist[:, 0].cpu().numpy()
            contact_out[idx, j] = contact[:, 0].cpu().numpy()
            alive_out[idx, j] = alive[:, 0].cpu().numpy()
    return distance_out, contact_out, alive_out


def creature_means(creature, values, creature_count):
    """Per creature mean of `values` (NaN rows ignored; NaN for creatures without rows)."""
    keep = ~np.isnan(values)
    return per_creature(creature, np.nonzero(keep)[0], values[keep], creature_count)


def distance_errors(predicted, real_distance):
    """Absolute error at each step of STEPS over the rows whose run is longer than the step (NaN otherwise)."""
    return {j: np.abs(predicted[:, j - 1] - real_distance[:, j]) for j in STEPS}


def model_row_metrics(distance, contact, alive, long, mid_alive, mid):
    """Per-row values of one rolled model (NaN where a row does not count)."""
    rows = {f"dist_{j}": v for j, v in distance_errors(distance, long["real_distance"]).items()}
    ends_in_contact = long["end"] == "contact"
    first_contact = np.where(contact.any(1), contact.argmax(1) + 1, NO_CONTACT).astype(float)
    length = long["length"].astype(float)
    only_contact = lambda values: np.where(ends_in_contact, values, np.nan)
    rows["contact_predicted"] = only_contact((first_contact <= LONG_HORIZON).astype(float))
    rows["contact_within_3"] = only_contact((np.abs(first_contact - length) <= CONTACT_WINDOW).astype(float))
    rows["contact_early_before_5"] = only_contact((first_contact < EARLY_CONTACT_BEFORE).astype(float))
    rows["contact_signed_error"] = only_contact(first_contact - length)
    gone_at_end = ~alive[np.arange(len(length)), np.minimum(long["length"], LONG_HORIZON) - 1]
    rows["target_gone_at_end"] = only_contact(gone_at_end.astype(float))
    predicted_present = mid_alive[np.arange(len(mid["length"])), mid["length"] - 1]
    mid_rows = {"mid_agree": (predicted_present == mid["real_present"]).astype(float), "mid_pred_present": predicted_present.astype(float),
                "mid_real_present": mid["real_present"].astype(float)}
    pooled = {"first_contact": first_contact[ends_in_contact], "real_contact": length[ends_in_contact]}
    return rows, mid_rows, pooled


def baseline_row_metrics(long, step):
    start = long["real_distance"][:, 0]
    copy = {f"dist_{j}": np.abs(start - long["real_distance"][:, j]) for j in STEPS}
    constant = {f"dist_{j}": np.abs(np.maximum(start - j * step, 0) - long["real_distance"][:, j]) for j in STEPS}
    return copy, constant


def summarise(per_seed_creature, creature_count, rng):
    """Mean over creatures per seed, seed range, and the paired contrasts on the seed-averaged per-creature values."""
    rows, averaged = {}, {}
    for name, seeds in per_seed_creature.items():
        rows[name], averaged[name] = {}, {}
        for metric in seeds[0]:
            per_seed_means = [float(np.nanmean(seeds[s][metric])) for s in range(len(seeds))]
            seed_average = np.nanmean([seeds[s][metric] for s in range(len(seeds))], 0)
            averaged[name][metric] = seed_average
            rows[name][metric] = dict(mean=float(np.nanmean(seed_average)), seed_min=min(per_seed_means), seed_max=max(per_seed_means),
                                      per_seed=per_seed_means, creatures=int(np.sum(~np.isnan(seed_average))))
    contrasts = {}
    for first, second in CONTRASTS:
        if first not in rows or second not in rows:
            continue
        for metric in rows[first]:
            if metric not in rows[second]:
                continue
            pair = ~np.isnan(averaged[first][metric]) & ~np.isnan(averaged[second][metric])
            if pair.sum() < 2:
                continue
            difference, low, high = bootstrap_diff(averaged[first][metric][pair], averaged[second][metric][pair], rng)
            spread = max(rows[first][metric]["seed_max"] - rows[first][metric]["seed_min"], rows[second][metric]["seed_max"] - rows[second][metric]["seed_min"])
            contrasts[f"{first}-{second}:{metric}"] = dict(diff=difference, ci_lo=low, ci_hi=high, creatures=int(pair.sum()), seed_range=spread,
                                                         interval_excludes_0=bool(low > 0 or high < 0), larger_than_seed_range=bool(abs(difference) > spread))
    return rows, contrasts


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--json", default="docs/reports/figures/a6_long_rollout_v5/results.json")
    args = parser.parse_args()
    started = time.time()
    device = "mps" if torch.backends.mps.is_available() else "cpu"
    step, step_rows = constant_step()
    print(f"constant step {step:.3f} units per APPROACH (a6_collect2 train trials 1-6, {step_rows:,} rows) ({time.time() - started:.0f}s)", flush=True)
    data, creature_count = collect_rows()
    long, mid = data["long"], data["mid"]
    long_creatures = np.unique(long["creature"])
    contact_creatures = np.unique(long["creature"][long["end"] == "contact"])
    print(f"long runs {len(long['length']):,} from {len(long_creatures)} creatures; ends {dict(zip(*np.unique(long['end'], return_counts=True)))}; "
          f"medium runs {len(mid['length']):,} from {len(np.unique(mid['creature']))} creatures ({time.time() - started:.0f}s)", flush=True)

    per_seed_creature, pooled = {}, {}
    copy_rows, constant_rows = baseline_row_metrics(long, step)
    for name, row_values in (("copy", copy_rows), ("constant_step", constant_rows)):
        per_seed_creature[name] = {0: {metric: creature_means(long["creature"], values, creature_count) for metric, values in row_values.items()}}
    for name, paths in ROWS.items():
        model_is_new = name in NEW_REPRESENTATION
        long_inputs = data["long_new"] if model_is_new else data["long_old"]
        mid_inputs = data["mid_new"] if model_is_new else data["mid_old"]
        per_seed_creature[name], pooled[name] = {}, {}
        for seed, path in enumerate(paths):
            checkpoint = torch.load(path, map_location=device)
            model = (build_objects(checkpoint) if model_is_new else build(checkpoint)).to(device)
            model.load_state_dict(checkpoint["state"], strict=True)
            model.eval()
            distance, contact, alive = roll(model, long_inputs, device, model_is_new, LONG_HORIZON)
            _, _, mid_alive = roll(model, mid_inputs, device, model_is_new, MID_HORIZON)
            long_values, mid_values, pooled_values = model_row_metrics(distance, contact, alive, long, mid_alive, mid)
            metrics = {metric: creature_means(long["creature"], values, creature_count) for metric, values in long_values.items()}
            metrics.update({metric: creature_means(mid["creature"], values, creature_count) for metric, values in mid_values.items()})
            per_seed_creature[name][seed] = metrics
            pooled[name][seed] = dict(median_first_contact=float(np.median(pooled_values["first_contact"])), median_real_contact=float(np.median(pooled_values["real_contact"])),
                                      rows_contact=int(len(pooled_values["real_contact"])))
            print(f"{name} seed {seed} done ({time.time() - started:.0f}s)", flush=True)
        M.USE_WINDOW, M.USE_PHASE, M.WINDOW_LEN = False, False, None

    rows, contrasts = summarise(per_seed_creature, creature_count, np.random.default_rng(0))
    print("\nDistance error of the target on long runs (units; mean over creatures, seed range in brackets; creatures contributing)")
    for name in ("copy", "constant_step", "v3", "v4", "v5", "v6"):
        cells = [f"{rows[name][f'dist_{j}']['mean']:.2f} [{rows[name][f'dist_{j}']['seed_min']:.2f}, {rows[name][f'dist_{j}']['seed_max']:.2f}]" for j in STEPS]
        print(f"  {name:<14}" + " | ".join(f"{j}: {cell}" for j, cell in zip(STEPS, cells)))
    print("  creatures per step:", {j: rows["v5"][f"dist_{j}"]["creatures"] for j in STEPS})
    print("\nContact (long runs ending in contact) and target loss")
    for name in ("v3", "v4", "v5", "v6"):
        r = rows[name]
        cell = lambda m: f"{r[m]['mean']:.3f} [{r[m]['seed_min']:.3f}, {r[m]['seed_max']:.3f}]"
        print(f"  {name}: predicts {cell('contact_predicted')}; within 3 {cell('contact_within_3')}; early <5 {cell('contact_early_before_5')}; "
              f"signed {cell('contact_signed_error')}; gone at end {cell('target_gone_at_end')}; medium agree {cell('mid_agree')} "
              f"(real {cell('mid_real_present')}, predicted {cell('mid_pred_present')}); medians pred/real {[(p['median_first_contact'], p['median_real_contact']) for p in pooled[name].values()]}")
    print("\nPaired contrasts (95% interval over creatures)")
    for key, c in contrasts.items():
        print(f"  {key}: {c['diff']:+.3f} [{c['ci_lo']:+.3f}, {c['ci_hi']:+.3f}] n={c['creatures']} seed range {c['seed_range']:.3f}")
    summary = dict(constant_step=step, constant_step_rows=step_rows, creatures_total=creature_count, long_runs=int(len(long["length"])),
                   long_creatures=int(len(long_creatures)), contact_creatures=int(len(contact_creatures)),
                   long_ends={k: int(v) for k, v in zip(*np.unique(long["end"], return_counts=True))},
                   long_lengths=dict(median=float(np.median(long["length"])), max=int(long["length"].max())),
                   long_rows_per_step={j: int((long["length"] > j).sum()) for j in STEPS},
                   mid_runs=int(len(mid["length"])), mid_creatures=int(len(np.unique(mid["creature"]))),
                   rows=rows, contrasts=contrasts, pooled=pooled)
    os.makedirs(os.path.dirname(args.json), exist_ok=True)
    with open(args.json, "w") as handle:
        json.dump(summary, handle, indent=1)
    per_creature_cache = {name: {str(seed): {metric: [None if np.isnan(x) else float(x) for x in values] for metric, values in metrics.items()}
                                 for seed, metrics in seeds.items()} for name, seeds in per_seed_creature.items()}
    with open(args.json.replace(".json", "_per_creature.json"), "w") as handle:
        json.dump(per_creature_cache, handle)
    print(f"written {args.json} ({time.time() - started:.0f}s)")


if __name__ == "__main__":
    main()
