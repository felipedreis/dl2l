"""Evaluation of docs/experiments/a6_scene_v5_recipe.md, section 5 (protocol of docs/experiments/a6_scene_comparison_recipe.md, section 4).

Validation trial 7 of a6_collect2 only (trial 8 is never read). Rows:
- v5, v6 (seeds 0, 1, 2): the one-slot-per-object scenes with sense flags (ml/scene/data_objects.py, prepared by ml/scene/prepare_objects.py);
- v3, v4 (their existing checkpoints, three seeds each as in the earlier comparison): scenes built with the OLD builder (ml/scene/data.py: one
  slot per object, first entry kept, no flags) from the same validation data;
- copy (nothing changes), table (fitted on the train trials of a6_collect2), gbm (analysis/diagnostics/a6_scene_v5_gbm.py; no rollouts).

Every row is scored against the same truth: the labels of the new builder. Both builders give the same rows and the same objects in the same
slots (checked below), so only the inputs differ; the old builder's next-cycle geometry would differ from the new one where the object's first
entry next cycle is a touch.

Per validation creature (15), each metric is averaged over a row's seeds; the paired 95% interval of a difference comes from resampling the
creatures (5,000 resamples); the seed range is the range of the per-seed means. Nothing is called a pass or a fail. The recipe's reading rule
(a difference is detectable only if the interval excludes 0 and the difference exceeds the seed range) is stored as `detectable` per contrast.

Split by the target's senses this cycle (the groups overlap, as the words do): `seen` (seen, whatever else), `only_smelled` (smelled, neither
seen nor touched), `touched` (touched, whatever else). Rows whose target is the creature itself are in none of them.

In 3-step rollouts the sense flags of v5/v6 are held at their values of the first cycle (the model does not predict flags); a slot the model
drops is zeroed, flags included.

Run: PYTHONPATH=. ml/.venv/bin/python -m analysis.diagnostics.a6_scene_v5_compare"""
import argparse
import json
import os
import time

import numpy as np
import torch
from sklearn.metrics import roc_auc_score

import ml.scene.model as M
from analysis.diagnostics.a6_scene_compare import bootstrap_diff, groups_of, metrics_from_outputs, per_creature, rollout_rows
from analysis.diagnostics.a6_scene_offline import keys_of, lookup, tables
from ml.scene import data as D
from ml.scene.data_objects import trial_tag
from ml.scene.model import featurise, push_history, to_batch
from ml.scene.model_objects import build_objects, featurise_objects
from ml.scene.model_variants import build

RAW = "/Users/felipeduarte/IdeaProjects/dl2l/ml/data_a6_collect2"
OLD_CHECKPOINTS = "/Users/felipeduarte/IdeaProjects/dl2l/ml/checkpoints"
DATA = "ml/data_prepared_a6_scene_v5"
CK = "ml/checkpoints"
VALIDATION_TRIAL = 7
ROWS = {
    "v5": [f"{CK}/a6_scene_v5_s{s}/scene_model.pt" for s in range(3)],
    "v6": [f"{CK}/a6_scene_v6_s{s}/scene_model.pt" for s in range(3)],
    "v3": [f"{OLD_CHECKPOINTS}/a6_scene_v3/scene_model.pt", f"{OLD_CHECKPOINTS}/a6_scene_v3_seed1/scene_model.pt",
           f"{OLD_CHECKPOINTS}/a6_scene_v3_seed2/scene_model.pt"],
    "v4": [f"{OLD_CHECKPOINTS}/a6_scene_v4/scene_model.pt", f"{OLD_CHECKPOINTS}/a6_scene_v4_seed1/scene_model.pt",
           f"{OLD_CHECKPOINTS}/a6_cmp/v4_s2/scene_model.pt"],
}
NEW_REPRESENTATION = {"v5", "v6"}
GBM = "ml/checkpoints/a6_scene_v5_gbm/val_predictions.npz"
EAT = D.ACTIONS.index("EAT")
FOOD = [D.TYPES.index("RED_APPLE"), D.TYPES.index("GREEN_APPLE")]
METRICS = ["dist_APPROACH", "dist_AVOID", "dist_ESCAPE", "dist_other", "auc_all", "auc_EAT_food", "mse_hunger", "mse_sleep", "mse_pain",
           "mse_tedium", "hunger_routine_mae", "hunger_steps_caught", "sleep_after_SLEEP_mae", "tedium_WANDER_mae", "jaccard_3", "hunger_cum_3"]
SPLITS = {"all": None, "seen": lambda code: (code & 1) > 0, "only_smelled": lambda code: code == 2, "touched": lambda code: (code & 4) > 0}
CONTRASTS = [("v6", "v5"), ("v3", "v5"), ("v4", "v5"), ("v3", "v6"), ("v4", "v6"), ("copy", "v5"), ("table", "v5"), ("gbm", "v5"),
             ("copy", "v6"), ("table", "v6"), ("gbm", "v6"), ("v4", "v3")]


def old_builder_validation():
    """The validation scenes of v3/v4: the old builder on trial 7 (with the 24-cycle window v4 reads), deterministic trial ids."""
    parts = []
    for density in ("dense", "mid", "sparse"):
        part = D.build_trial(RAW, density, VALIDATION_TRIAL, window=24)
        part["trial_id"] = np.full(len(part["action"]), trial_tag(density, VALIDATION_TRIAL), dtype=np.int64)
        parts.append(part)
    return D.concat(parts)


def check_same_rows_and_slots(old, new):
    for name in ("creature", "cycle", "trial_id", "action", "key", "mask", "typ", "tkey", "h", "dh"):
        assert np.array_equal(old[name], new[name]), f"old and new builder differ in {name}"


def scene_features(model_is_new, typ, dist, sin, cos, contact, flags, mask):
    if model_is_new:
        return featurise_objects(typ, dist, sin, cos, contact, flags[0], flags[1], flags[2], mask)
    return featurise(typ, dist, sin, cos, contact, mask)


def batch_flags(inputs, idx, device):
    if "sees" not in inputs:
        return None
    return [torch.as_tensor(inputs[f][idx], device=device) for f in ("sees", "smells", "touches")]


def one_step_outputs(model, inputs, device, model_is_new):
    """Present probability [N,S], predicted next distance [N,S], change of the drives [N,4]."""
    count = len(inputs["action"])
    present, distance, drives = np.zeros((count, D.S), np.float32), np.zeros((count, D.S), np.float32), np.zeros((count, 4), np.float32)
    for start in range(0, count, 8192):
        idx = np.arange(start, min(start + 8192, count))
        b = to_batch(inputs, idx, device)
        features = scene_features(model_is_new, b["typ"], b["dist"], b["sin"], b["cos"], b["contact"], batch_flags(inputs, idx, device), b["mask"])
        with torch.no_grad():
            out = model(features, b["mask"], b["is_target"], b["action"], b["h"], b["prev_action"], b["prev_dh"])
        present[idx] = torch.sigmoid(out["present"]).cpu().numpy()
        distance[idx] = (b["dist"] + D.VISION * out["geo"][..., 0]).cpu().numpy()
        drives[idx] = out["dh"].cpu().numpy()
    return dict(present=present, dist=distance, dh=drives)


def afforded_jaccard(typ, contact_a, alive_a, contact_b, alive_b):
    """Jaccard of the afforded (object, action) sets of two versions of the same slots."""
    afford = lambda c, m: D.afforded(typ, c) & m[..., None]
    first, second = afford(contact_a, alive_a), afford(contact_b, alive_b)
    inter, union = (first & second).sum((1, 2)), (first | second).sum((1, 2))
    return np.where(union > 0, inter / np.maximum(union, 1), 1.0)


def true_scene_after(truth, idx, start_keys, start_typ, start_mask, steps, device):
    """Which of the start slots are still there after `steps` steps and their contact, from the truth labels of row idx + steps - 1."""
    last = to_batch(truth, idx + steps - 1, device)
    same = (start_keys.unsqueeze(2) == last["key"].unsqueeze(1)) & last["mask"].unsqueeze(1)
    has, position = same.any(2), same.float().argmax(2)
    present = (has & torch.gather(last["n_present"], 1, position)) | ((start_typ == D.SELF) & start_mask)
    return present.cpu().numpy(), torch.gather(last["n_contact"], 1, position).cpu().numpy()


def rollout_per_row(model, inputs, truth, rows, device, model_is_new, steps=3):
    """Per start row: Jaccard of the afforded sets after `steps` steps with the creature's real acts, and the accumulated hunger error."""
    jaccard, hunger_error = [], []
    for start in range(0, len(rows), 4096):
        idx = rows[start:start + 4096]
        b0 = to_batch(inputs, idx, device)
        typ, key = b0["typ"], b0["key"]
        dist, sin, cos, contact, alive, h = b0["dist"].clone(), b0["sin"].clone(), b0["cos"].clone(), b0["contact"].clone(), b0["mask"].clone(), b0["h"].clone()
        flags = batch_flags(inputs, idx, device)
        is_self = typ == D.SELF
        h_start = h.clone()
        prev_a, prev_d = b0["prev_action"].clone(), b0["prev_dh"].clone()
        for j in range(steps):
            step = to_batch(truth, idx + j, device)
            target_key = torch.as_tensor(truth["tkey"][idx + j], device=device)
            is_target = (key == target_key.unsqueeze(1)) & alive
            features = scene_features(model_is_new, typ, dist, sin, cos, contact, flags, alive)
            with torch.no_grad():
                out = model(features, alive, is_target, step["action"], h, prev_a, prev_d)
            prev_a, prev_d = push_history(prev_a, prev_d, step["action"], out["dh"])
            dist = torch.where(is_self, dist, (dist + D.VISION * out["geo"][..., 0]).clamp(min=0))
            sin = torch.where(is_self, sin, sin + out["geo"][..., 1])
            cos = torch.where(is_self, cos, cos + out["geo"][..., 2])
            norm = torch.sqrt(sin ** 2 + cos ** 2).clamp(min=1e-6)
            sin, cos = torch.where(is_self, sin, sin / norm), torch.where(is_self, cos, cos / norm)
            contact = torch.where(is_self, contact, torch.sigmoid(out["contact"]) > 0.5)
            alive = alive & (is_self | (torch.sigmoid(out["present"]) > 0.5))
            h = h + out["dh"]
        true_present, true_contact = true_scene_after(truth, idx, key, typ, b0["mask"], steps, device)
        jaccard.append(afforded_jaccard(typ.cpu().numpy(), true_contact, true_present, contact.cpu().numpy(), alive.cpu().numpy()))
        true_hunger = sum(truth["dh"][idx + j, 0] for j in range(steps))
        hunger_error.append(np.abs((h - h_start).cpu().numpy()[:, 0] - true_hunger))
    return np.concatenate(jaccard), np.concatenate(hunger_error)


def copy_rollout_per_row(truth, rows, device, steps=3):
    """Nothing changes: the start scene against the true scene after `steps` steps; hunger error = the true accumulated change."""
    jaccard = []
    for start in range(0, len(rows), 4096):
        idx = rows[start:start + 4096]
        b0 = to_batch(truth, idx, device)
        true_present, true_contact = true_scene_after(truth, idx, b0["key"], b0["typ"], b0["mask"], steps, device)
        jaccard.append(afforded_jaccard(b0["typ"].cpu().numpy(), true_contact, true_present, b0["contact"].cpu().numpy(), b0["mask"].cpu().numpy()))
    return np.concatenate(jaccard), np.abs(sum(truth["dh"][rows + j, 0] for j in range(steps)))


def eat_food_auc(out, truth, gid, row_filter):
    """Per creature: AUC of 'still there' for the target of an EAT on food (NaN where a creature has only one outcome)."""
    count = gid.max() + 1
    result = np.full(count, np.nan)
    if out.get("present") is None:
        return result
    is_target = (truth["key"] == truth["tkey"][:, None]) & truth["mask"]
    chosen = is_target & (truth["action"] == EAT)[:, None] & np.isin(truth["typ"], FOOD) & row_filter[:, None]
    rows, slots = np.nonzero(chosen)
    for g in range(count):
        mine = gid[rows] == g
        labels = truth["n_present"][rows[mine], slots[mine]]
        if len(labels) and 0 < labels.mean() < 1:
            result[g] = roc_auc_score(labels, out["present"][rows[mine], slots[mine]])
    return result


def subset(arrays, row_filter):
    return {k: (v[row_filter] if v is not None and hasattr(v, "shape") and len(v) == len(row_filter) else v) for k, v in arrays.items()}


def metrics_for_split(out, truth, gid, row_filter, rollout=None, rollout_rows_=None):
    """All metrics of one row restricted to the transitions in `row_filter` (per creature, NaN where a creature has none)."""
    count = int(gid.max() + 1)
    sub_truth, sub_gid = subset(truth, row_filter), gid[row_filter]
    sub_out = {k: (None if v is None else v[row_filter]) for k, v in out.items()}
    metrics = metrics_from_outputs(sub_out, sub_truth, sub_gid) if row_filter.any() else {}
    metrics = {k: pad(v, count) for k, v in metrics.items()}
    if out.get("present") is not None:
        metrics["auc_EAT_food"] = eat_food_auc(out, truth, gid, row_filter)
    if rollout is not None:
        keep = row_filter[rollout_rows_]
        metrics["jaccard_3"] = per_creature(gid, rollout_rows_[keep], rollout[0][keep], count) if rollout[0] is not None else None
        metrics["hunger_cum_3"] = per_creature(gid, rollout_rows_[keep], rollout[1][keep], count)
        metrics = {k: v for k, v in metrics.items() if v is not None}
    return metrics


def pad(values, count):
    """metrics_from_outputs sizes its arrays by the largest creature id present in the subset: pad to all creatures with NaN."""
    out = np.full(count, np.nan)
    out[:len(values)] = values
    return out


def summarise(per_seed, rng):
    """Mean over the seeds' per-creature values, seed range, and the paired contrasts."""
    summary = {}
    for split in SPLITS:
        rows = {}
        averaged = {}
        for name, seeds in per_seed.items():
            entry = {}
            averaged[name] = {}
            for metric in METRICS:
                if not all(metric in seeds[s][split] for s in seeds):
                    continue
                per_creature_mean = np.nanmean([seeds[s][split][metric] for s in seeds], 0)
                means = [float(np.nanmean(seeds[s][split][metric])) for s in seeds]
                averaged[name][metric] = per_creature_mean
                entry[metric] = dict(mean=float(np.nanmean(per_creature_mean)), seed_min=min(means), seed_max=max(means), n_seeds=len(means),
                                     creatures=int(np.sum(~np.isnan(per_creature_mean))))
            rows[name] = entry
        contrasts = {}
        for a, b in CONTRASTS:
            if a not in rows or b not in rows:
                continue
            for metric in METRICS:
                if metric not in rows[a] or metric not in rows[b]:
                    continue
                pair = ~np.isnan(averaged[a][metric]) & ~np.isnan(averaged[b][metric])
                if pair.sum() < 2:
                    continue
                difference, low, high = bootstrap_diff(averaged[a][metric][pair], averaged[b][metric][pair], rng)
                spread = max(rows[a][metric]["seed_max"] - rows[a][metric]["seed_min"], rows[b][metric]["seed_max"] - rows[b][metric]["seed_min"])
                contrasts[f"{a}-{b}:{metric}"] = dict(diff=difference, ci_lo=low, ci_hi=high, creatures=int(pair.sum()), seed_range=spread,
                                                     detectable=bool((low > 0 or high < 0) and abs(difference) > spread))
        summary[split] = {"rows": rows, "contrasts": contrasts}
    return summary


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--json", default="docs/reports/figures/a6_scene_v5/results.json")
    parser.add_argument("--only", default=None, help="comma list of neural rows to evaluate (debugging)")
    args = parser.parse_args()
    started = time.time()
    device = "mps" if torch.backends.mps.is_available() else "cpu"
    truth = dict(np.load(f"{DATA}/val.npz"))
    old_inputs = old_builder_validation()
    check_same_rows_and_slots(old_inputs, truth)
    train = dict(np.load(f"{DATA}/train.npz"))
    gid = groups_of(truth)
    count = int(gid.max() + 1)
    print(f"validation transitions {len(truth['action']):,}, creatures {count}", flush=True)
    sample = rollout_rows(truth)
    filters = {name: (np.ones(len(truth["action"]), bool) if rule is None else rule(truth["target_sense"])) for name, rule in SPLITS.items()}
    sizes = {name: int(f.sum()) for name, f in filters.items()}
    per_seed = {}

    tab = tables(train)
    slot_keys, drive_keys, _ = keys_of(truth, np.arange(len(truth["action"])))
    not_self = truth["mask"] & (truth["typ"] != D.SELF)
    table_present = np.zeros(truth["mask"].shape, np.float32)
    table_present[not_self] = lookup(tab["pres"], slot_keys[not_self], tab["prior_pres"])
    baselines = {
        "copy": (dict(present=None, dist=truth["dist"], dh=np.zeros((len(truth["action"]), 4), np.float32)), copy_rollout_per_row(truth, sample, device)),
        "table": (dict(present=table_present, dist=None, dh=lookup(tab["dh"], drive_keys, 0.0).astype(np.float32)), None),
    }
    if os.path.exists(GBM):
        g = np.load(GBM)
        baselines["gbm"] = (dict(present=g["present"], dist=g["dist"], dh=g["dh"]), None)
    for name, (out, rollout) in baselines.items():
        per_seed[name] = {0: {split: metrics_for_split(out, truth, gid, f, rollout, sample) for split, f in filters.items()}}

    for name, paths in ROWS.items():
        if args.only is not None and name not in args.only.split(","):
            continue
        per_seed[name] = {}
        model_is_new = name in NEW_REPRESENTATION
        inputs = truth if model_is_new else old_inputs
        for seed, path in enumerate(paths):
            if not os.path.exists(path):
                print("missing", path)
                continue
            checkpoint = torch.load(path, map_location=device)
            model = (build_objects(checkpoint) if model_is_new else build(checkpoint)).to(device)
            model.load_state_dict(checkpoint["state"], strict=True)
            model.eval()
            out = one_step_outputs(model, inputs, device, model_is_new)
            rollout = rollout_per_row(model, inputs, truth, sample, device, model_is_new)
            per_seed[name][seed] = {split: metrics_for_split(out, truth, gid, f, rollout, sample) for split, f in filters.items()}
            print(f"{name} seed {seed} done ({time.time() - started:.0f}s)", flush=True)
        M.USE_WINDOW, M.USE_PHASE, M.WINDOW_LEN = False, False, None

    summary = {"creatures": count, "transitions": sizes, "rollout_rows": int(len(sample)), "summary": summarise(per_seed, np.random.default_rng(0))}
    os.makedirs(os.path.dirname(args.json), exist_ok=True)
    json.dump(summary, open(args.json, "w"), indent=1)
    cache = {name: {str(seed): {split: {k: [None if np.isnan(x) else float(x) for x in v] for k, v in m.items()} for split, m in splits.items()}
                    for seed, splits in seeds.items()} for name, seeds in per_seed.items()}
    json.dump(cache, open(args.json.replace(".json", "_per_creature.json"), "w"))
    print(f"written {args.json} ({time.time() - started:.0f}s)")


if __name__ == "__main__":
    main()
