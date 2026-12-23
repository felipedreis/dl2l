> **OBSOLETE (2026-12-05).** Replaced by `jepa-worldmodel-design.md`: scoring one (object, action) candidate at a time was the wrong design. Kept for its data facts (section 0).

# Stage 1: train the planner's world model and check it offline (epic #139)

Status: **for approval, 2026-11-27.** Parent plan: `jepa-planner-species-model.md`, stage 1. Data: `ml/data_a6_collect` (recipe `a6_collect_recipe.md`).
Out of scope: Java contract v2, `PlannerEstimator`, depth-1 planner, beam search, ensemble/variance heads, OOD gate, calibration.

## 0. Premises the data contradict (read first; checked with duckdb on all 24 trials)
1. **Decisions happen every cycle** (cycle gap 1 for every creature), so "next decision cycle" = cycle + 1.
2. **K is not "near 0 for most acts".** Hunger and pain are, but tedium has a fixed per-act K on almost every row: +0.02 (APPROACH, AVOID, EAT, ESCAPE),
   +0.05 (OBSERVE), -0.05 (WANDER). Non-SLEEP decisions have a K row 92% of the time; the 8% without one are WANDER with tedium at its floor 0.18.
3. **Multiple K rows per cycle are two different things:** components of the same act (EAT = hunger/pain row + tedium row) **and** the K of the
   previous cycle's SLEEP (a row with only d_sleep ≈ -0.030, at cycle + 1; 99.8% of such rows follow a SLEEP). Sum per cycle is wrong for the second kind.
   Only 18% of SLEEPs have a K row; the others have h_sleep at its floor. h_sleep never exceeds 0.43 in the whole run.
4. **SLEEP and WANDER do not always target `self`:** 23% of decisions target self; SLEEP/WANDER on a real object is common (e.g. SLEEP→CACTUS).
5. **`decision_percepts` is the candidate set, not the field of view.** The target is always in it at t, but is missing at t+1 in 21-25% of
   transitions for *every* action, OBSERVE included. "Lost" means "no longer a candidate", not only "out of view". EAT on red/green apples loses
   27%, aloe 43%: part of that is consumption, which is a real consequence the planner needs.
6. `self` percepts have distance 0 and an unwrapped heading as `angle` (range -7.7..8.1), not a bearing. Object distance is clipped at the vision
   radius 150 (`Constants.DEFAULT_VISION_FIELD_RADIUS`; p99 153, a handful up to 1923). Contact = within the type's `FullAppraisal.contactDistance`.
7. `torch` is not installed in the system `python3` that ansible calls (`ml/requirements.txt` is not installed anywhere visible). Needs a venv.

## 1. Dataset assembly: `ml/scripts/prepare_planner_dataset.py` (new; the old `prepare_dataset.py` stays for history)
One row per decision (creature_key, cycle), read with duckdb from `<data>/<density>/trial_<n>/`:
| Field | Source and rule |
|---|---|
| `x_t` (11) | the target's row in `decision_percepts` at (creature, cycle, object_key = target_key); features in `EngramKeyEncoder` order: one-hot of RED, GREEN, GRAY, ROTTEN (reserved, always 0), CACTUS, ALOE, self; min(distance/150, 1); sin, cos of angle; contact |
| `h_t` (4) | `decision_steps.h_hunger..h_tedium` |
| `a_t` | index in `[APPROACH, AVOID, EAT, ESCAPE, OBSERVE, SLEEP, WANDER]` |
| `K_t` (4) | non-SLEEP: sum of the cycle's `cycle_outcomes` rows, excluding a sleep-only row (d_sleep ≠ 0, others 0) when cycle - 1 was SLEEP. SLEEP: that sleep-only row at cycle + 1. No row → K = 0 |
| `x_{t+1}` (11), `present` | the same `object_key` in `decision_percepts` at cycle + 1; `present = 0` if absent (x_{t+1} zero-filled) |
| `self_target`, `terminal`, `last` | target is self; creature died after this cycle; last cycle on record |
Rules: self-targeted rows and `present = 0` rows are excluded from L_pred, kept for the cost head. The last 20 cycles of each **surviving** creature are
dropped (the export-block tail of D5 can miss their K). For creatures that die, the last row is kept with `terminal = 1` (death's lethal deviation is
not a K row; the cost head does not learn it, the planner will treat hunger at the ceiling as terminal in stage 3).
Standardisation: mean/sd of the 4 continuous percept features, of h and of K per drive, fitted on train and written to `stats.json` with the
feature, action and drive orders. **Split by trial index in every density:** train 1-6 (4.03M decisions), validation 7 (0.57M), test 8 (0.70M, not opened in stage 1).
Outputs in `ml/data_prepared_a6_worldmodel/`: `train/val/test.parquet` (float32, ~35 columns; ~150-300 MB total, assumption),
`val_candidates.parquet` (every candidate of every validation decision, 1.59M rows, for checks d and e), `stats.json`.
Expected predictor rows: 4.03M × 0.77 non-self × ~0.78 present ≈ 2.4M.

## 2. Model: `ml/jepa/planner_model.py` (new)
| Module | Shape | Note |
|---|---|---|
| `Encoder` (reused from `model.py`) | x 11 → 128 → 128 → z 32 | LayerNorm MLP; 32 because the input is 11-dim and mostly discrete, 64 would be idle dims |
| target encoder | EMA copy of the encoder, decay 0.996 | as `train_species.py` does |
| `Predictor` (reused) | [z 32, a one-hot 7] → 128 → 128 → ẑ_{t+1} 32 | h does **not** enter: object dynamics given the action do not depend on drives, and leaving h out keeps the policy out of the dynamics |
| `PresenceHead` (new) | [z, a] → 64 → 1 logit | p(target still a candidate at t+1); trained on all non-self rows; lets search end a branch after "eaten" |
| `CostHead` (new) | [sg(z) 32, a 7, h_std 4] → 128 → 128 → K̂ 4 | stop-gradient into encoder and predictor, so value never shapes the representation or the dynamics |
In search (stage 3) h rolls forward as h + K̂, and the head reads ẑ. All sizes are starting values. Ensemble/variance heads can be added later on
the frozen encoder/predictor without retraining them, because the cost head is a separate module.

## 3. Loss and imbalance: `ml/jepa/planner_train.py` (new)
L = L_pred + λ_v·VICReg(z_t) + λ_p·BCE(presence) + λ_c·L_cost, starting λ_v = 0.1, λ_p = 0.1, λ_c = 1.
- L_pred = MSE(ẑ_{t+1}, sg(target_enc(x_{t+1}))) on non-self, present rows. **Explicit pairs, shuffled loader** (the old loader used `s_t[1:]` unshuffled).
- L_cost = Huber (δ = 1) on standardised K, mean over the 4 drives.
- **Imbalance:** cell = (object type, action, contact, hunger bin [0,2), [2,4), [4,6), [6,7]). Rows are drawn with a `WeightedRandomSampler`
  with weight ∝ 1/n_cell, capped at 20× the median weight, so EAT-on-CACTUS (6 166 train rows) and hunger ≥ 4 are seen often, without
  memorising a cell. The loss is unweighted on the sampled batch. Every error below is reported per cell and per drive, never only pooled.
Reused as is from `ml/jepa/train.py`: `vicreg_loss`, `_update_ema`. Not reused: `critic_loss` (hand-written targets), the `s_t[1:]` pairing,
`TrajectoryDataset` (`ml/jepa/dataset.py`). New `PlannerDataset` in `ml/jepa/planner_dataset.py`, returning `x_t` first (so `evaluate.collect_latents` works unchanged).

## 4. Run mechanics
- **Local, this Mac (MPS).** About 55k parameters, ~4M sampled rows per epoch at batch 1024; estimate 1-3 min per epoch, 30 epochs ≈ 1 h
  (assumption, measured on epoch 1). CCAD is not needed. A venv with `ml/requirements.txt` first.
- Spec `training/a6_worldmodel.yml`: `source_experiment: a6_collect`, `variants: [planner]`, `epochs: 30`, `hyperparams: {batch: 1024, lr: 1e-3,
  sigreg: 0.1, crit: 1.0, ema: 0.996}`, upload on (HF model repo `dl2l-jepa`, folder `planner_v1`).
- Ansible: `variant: planner` dispatches to `scripts.prepare_planner_dataset` / `scripts.train_planner` (prepare_dataset, train_local and
  train_ccad roles), `scripts/validate_training.py` accepts it. Export writes TorchScript encoder, predictor, presence and cost head plus
  `stats.json` to `src/main/resources/models/planner_v1/`, **no `model_contract.json`** (the Java runtime reads only the root contract, so nothing changes at run time).
- Seed 0 for torch, numpy and the sampler. **Checkpoint:** the epoch with the lowest val score = L_pred/L_pred(copy) + L_cost/L_cost(cell mean), both cell-balanced, among epochs that pass the collapse gate.

## 5. Offline checks, fixed before training (validation trial 7; stage 1 is done when all pass)
Script `analysis/diagnostics/a6_worldmodel_offline.py`, report `docs/reports/a6_worldmodel_offline.md` (Purpose, Assumptions, Hypothesis, Results, Analysis).
| # | Check | Pass (thresholds are assumptions) |
|---|---|---|
| a | `check_collapse.py --variant planner` | no dim with variance < 1e-4; effective rank ≥ 6.4 (0.2 × 32, raised from 0.1 for this model) |
| b | predictor vs copy baseline ẑ_{t+1} = z_t, on present non-self rows; plus a linear probe ẑ → (distance ratio, contact) vs copying x_t | latent MSE ≤ 0.8 × copy pooled and ≤ 0.7 × copy on APPROACH, AVOID, ESCAPE; probe distance MAE below copy on those three. Presence AUC ≥ 0.7 |
| c | cost head vs per-(object, action) mean K from train, per drive | ≤ 0.9 × baseline MSE (cell-balanced) on hunger and tedium, the state-dependent drives; ≤ 1.05 × on sleep and pain; no cell with n ≥ 500 worse than 1.2 × |
| d | at contact, score EAT and AVOID on every contact candidate in `val_candidates` | sign and order of mean K̂ per type match the empirical val means: EAT hunger GREEN < RED < 0, GRAY and CACTUS ≈ 0 (\|K̂\| < 0.02); EAT pain CACTUS > +0.5, ALOE ≤ 0; AVOID \|K̂_hunger\|, \|K̂_pain\| < 0.02. Also within hunger ≥ 2 (n ≥ 200 per type) |
| e | "any prior" control: on decisions with ≥ 2 candidates, give the target the K̂ of a random other candidate (same action, same h) | real head MSE on contact rows ≤ 0.8 × shuffled, on hunger and pain |
(e) is the offline form of the stage-4 control (outputs permuted across candidates within a decision); it needs nothing beyond `val_candidates`.
Test trial 8 is not read in stage 1. If (c) or (d) fail with (a)-(b) passing, the first fix is letting the cost gradient into the encoder at 0.1×, then one retrain.

## 6. Files and tests
New: `ml/scripts/prepare_planner_dataset.py`, `ml/jepa/planner_model.py`, `ml/jepa/planner_dataset.py`, `ml/jepa/planner_train.py`,
`ml/scripts/train_planner.py`, `training/a6_worldmodel.yml`, `analysis/diagnostics/a6_worldmodel_offline.py`, the report.
Changed: `ml/scripts/check_collapse.py` and `ml/scripts/export_model.py` (a `planner` branch; `ml/jepa/evaluate.py` unchanged), `scripts/validate_training.py`,
the three ansible roles above. Old variants and `ml/jepa/{model,train,export}.py` code paths are left untouched.
Tests (`ml/tests/`, pytest, tiny synthetic tables, fixed seeds, no tolerance on luck):
- dataset: K sum of same-act rows; SLEEP row moved from c+1 to c and removed from c+1's act; missing K → 0; `present` and self masks;
  survivor tail dropped, `terminal` on the dead creature's last row; no trial in two splits; stats fitted on train only.
- model: output shapes; L_cost backward leaves encoder and predictor grads at exactly zero; EMA step matches the formula; sampler weights capped.
- `mvn package` is not affected (no Java change); `graphify update .` after the code.

## 7. Risks and decisions for you
- **Object-centric limit.** x is the target only: the model cannot see "food elsewhere" or a cactus next to the apple. Fine for stage 2 (at contact);
  in stage 3 search plans action sequences on one object at a time.
- **Starvation states dominate the hungry rows.** Hunger ≥ 4 is 6.6% of train rows pooled but 33% of sparse; those creatures all die. The
  sampler's hunger bins equalise the hunger levels, not the worlds, so dense-world contact states stay mostly low-hunger.
- **Thin cells.** EAT CACTUS: 6 166 train rows, 911 in validation (130 at hunger ≥ 4); EAT GREEN at hunger ≥ 4: 34 in validation. Check (d) at hunger ≥ 2
  is the finest bin the validation can support.
- **Sleep is nearly inert** (h_sleep ≤ 0.43, K on 18% of SLEEPs), so SLEEP is learned as a tedium/no-op action. Not a stage-1 problem; say it in the report.
- Latent-space MSE can look good on a shrinking latent: (a) and the probe in (b) are there for that.

**D1. Object-centric input for stage 1?** Recommendation: yes, the single target. A pooled context of other candidates is added only if stage 2 shows it is needed.
**D2. "Lost" at t+1:** drop from L_pred and learn a presence head (recommended), or only drop. The head costs one small module and makes "eaten" visible to search.
**D3. Starvation dominance:** sample by cell with the cap (recommended), or also balance densities in each batch. Recommendation: cells only; report every check per density as well.
**D4. Thresholds of §5:** approve them as written, or set your own before training. They are fixed once training starts.
