# JEPA planner: design note on the world model, the search and the arbiter (epic #139)

Status: **decisions recorded 2026-12-05** (section 6); open points marked. Supersedes the model sections of `jepa-planner-species-model.md` and all of `jepa-worldmodel-training.md`.
Tags: [data] duckdb on `ml/data_a6_collect/dense/trial_7`; [code] read in source; [verified] citation and claim checked on the web today; [memory] not checked.

## 0. Your four points, checked
1. **Whole scene: right**, with one refinement. The value of an act depends on the rest of the scene (what is left to eat, where the cactus is), so the state
   must be the scene. But the *dynamics* nearly factorise: objects do not move; one act moves the creature, and that rigid ego-motion changes every
   object's distance and bearing at once; the target alone can be eaten or touched. And an action has no meaning without its target ("APPROACH" what?),
   so the model's input is (scene, drives, action type, **target slot**), not (z, a).
2. **Two coupled states: right in principle, wrong on the example.** Approaching does not cost energy here [data, brief]: hunger rises by a fixed step of +0.0297 every 20 cycles (mean +0.0015 per cycle; corrected 2026-12-08) under every act except EAT. Internal ← external is narrow and mostly fixed constants (EAT by type, cactus pain, per-act tedium, SLEEP).
   External ← internal is real: speed grows with arousal (research diary), so the step size the model must predict depends on the drives.
3. **Affordances after a predicted step: right**, and the fix is cheap. Observations are already symbolic per object (type, distance, bearing, contact),
   so the "decoder" is just predicting those features per object; `FullAppraisal.actionsForPerception` then runs unchanged on the predicted scene
   (EAT/AVOID/ESCAPE-or-SLEEP/WANDER at contact; APPROACH/AVOID/SLEEP/OBSERVE/WANDER at distance; SLEEP/WANDER on self; orexin may remove SLEEP) [code].
4. **The critic belongs to the planner: right.** With the intrinsic cost fixed (`HomeostaticValue`: V(K|H) = d(H) - d(H+K)) and K = h' - h predicted,
   no cost head is needed inside the search; a learned critic is still needed for the **tail beyond the depth**, and here it is not optional (below).

**New finding that changes the plan [data].** The behaviour policy almost never repeats an approach: an APPROACH is followed by APPROACH on the same target
in 8% of cycles (runs: median 1, p99 2 cycles); 36% of decisions are uniform draws by an abstaining operant, 15% are epsilon. A far object (up to 150
units, steps of ~3-10, so tens of cycles away [assumption]) is out of reach of any affordable search depth (1-3). So a depth-limited planner sees no
value in approaching unless it has a tail value or an option-level model of "approach until contact". This is the same credit problem the episodic
memory had with APPROACH, moved into the planner.

## 1. Components and ownership
| Component | Learned or fixed | Computes / learns from | Must NOT |
|---|---|---|---|
| Perception set (`PartialAppraisal`) | fixed | per-object (type, distance, bearing, contact) + `self` | be replaced by a learned encoder for the first experiment |
| Scene dynamics | **learned** | (scene_t, h_t, act, target) → per-slot features at t+1 and P(slot still present); one-step transitions | predict new objects (respawn, entering view); see drives' value |
| Internal dynamics | **learned** (small) | same input → Δh (4 drives) at t+1 | predict value or cost; this is the state, not its worth |
| Affordance rules (`FullAppraisal`) | fixed | candidate acts from a (real or predicted) scene | be learned or relaxed inside the search |
| Intrinsic cost (`HomeostaticValue`) | fixed | V(Δĥ \| h) per step | be trained; it is the immutable cost (LeCun 2022) |
| Tail value (critic) | **learned** | value of (scene, h) beyond the depth, by TD on observed transitions | score single acts; it only closes the search |
| Search | fixed algorithm | expands afforded acts to depth d, sums discounted V, adds tail; returns Q, SE, σ per first act | choose by itself who controls |
| Arbiter | fixed rule | who has a voice, per spec §2 (common unit, decisiveness, budget) | look inside the planner's model |
| Reliability / calibration | measured, not trained | one-step prediction error of the executed act + value z (spec §2.4) | feed gradients into the model |

## 2. State and interface (recommendation)
**State** = a variable-size set of object slots (median 2, p95 8-9, p99 12 per cycle [data]) plus `self` (heading) plus h (4). **Model**: per-slot MLP
on [own features, is-target flag, action one-hot, h, mean-pooled context of the other slots] (DeepSets); heads per slot: Δdistance, Δsin/cos bearing,
contact, P(present); one pooled head for Δh. A 1-2 layer self-attention over slots is the next step up if the pooled context is too weak. Rollouts keep
the slots predicted present (thresholded or weighted) and never add objects, so the predicted world can only shrink: honest about what is unpredictable.

**How far from JEPA.** A JEPA predicts in a learned latent with an anti-collapse term (EMA target, VICReg/SIGReg) so it can ignore unpredictable
detail. Predicting the observed features directly is a structured, generative world model (closest: C-SWM, object slots + GNN, Kipf, van der Pol &
Welling 2020 [verified], though C-SWM is contrastive, i.e. latent). A latent buys little here: the observation is already ~11 numbers per object, and
the unpredictable part (new objects) is handled by not predicting new slots. It costs a lot: an encoder that can collapse (`check_collapse.py`), an
error metric that drifts with the encoder, and the decoder you need anyway for the affordances. Feature prediction also makes the prediction error a
fixed-scale signal (§3). **Recommendation:** predict features; call it a "learned structured world model", and say the JEPA design (LeCun 2022)
motivates the fixed intrinsic cost and the critic-as-tail, not the loss. The thesis claim ("a learned model of consequences helps") does not need the
word JEPA; claiming JEPA with feature prediction would be wrong. Alternatives: per-slot latent + feature decoder (Dreamer-like [memory], ~+1 week,
no expected gain); attention instead of DeepSets (small cost; only if the pooled context fails the offline check).

## 3. Search and the arbiter: what the literature says
| Source | What it does | Tag |
|---|---|---|
| Daw, Niv & Dayan 2005, *Nat Neurosci* 8:1704 | model-based vs model-free per (state, action); the less uncertain controls | [verified] |
| Keramati, Dezfouli & Piray 2011, *PLoS Comput Biol* 7:e1002055 | plan only when the value of information exceeds the time cost | [verified] |
| Lee, Shimojo & O'Doherty 2014, *Neuron* 81:687 | reliability of the model-based system from accumulated **state** prediction errors, of model-free from reward PEs | [verified] |
| Kool, Gershman & Cushman 2017, *Psychol Sci* 28 | arbitration by cost-benefit of each system, stakes-dependent | [verified, abstract] |
| Sutton 1990, ICML (Dyna) | the model generates experience that trains the cached values | [verified, abstract] |
| Hafner et al. 2019, PlaNet (ICML) | latent model + CEM, **replans every step** (MPC) | [verified] |
| Schrittwieser et al. 2020, MuZero (*Nature*) | model predicts reward, value, policy only; tree search with a value tail | [verified]; "no decoder" [memory] |
| Hansen, Wang & Su 2022, TD-MPC (ICML) | short-horizon MPC + terminal value learned by TD | [verified] |
| Hafner et al. 2022, Director (NeurIPS) | manager picks latent goals every K steps, worker reaches them | [verified] |

The ML side (PlaNet, MuZero, TD-MPC) has **no arbiter**: the planner is the policy, replans every step and closes the horizon with a learned value.
The neuroscience side arbitrates between **a model-based and a cached system per action**, never over a multi-step plan, and never with a planner that
has a tail critic. Commitment to a plan until surprise exists (options, Director's fixed K, event-triggered replanning) but no source I found ties it to
reliability-based arbitration. **The literature does not settle how a committed plan and an arbiter combine.**

**Options for dl2l.** (A) Planner as a third controller (current paper, §4.5): returns Q/SE/σ per candidate; consulted only at e ≥ 0.7 and when cheaper
controllers are indecisive. (B) Planner as executive: it always proposes; the arbiter only decides whether to trust it. (C) A, plus Lee-style
reliability: every cycle, **whoever chose**, compare the model's one-step prediction for the executed act with what was observed (per-slot features,
presence, Δh); its running error, normalised by the validation baseline (the EMA/baseline of `prediction_error_monitor.md`, but in feature space),
inflates the planner's SE. This is a second, faster calibration channel next to spec §2.4's value z: z needs a closed episode and checks value;
the one-step error arrives every cycle and checks dynamics. Neither alone suffices (perfect dynamics with a wrong tail still gives wrong values).
Per-cycle cost of C: one forward pass of the executed act; search stays budget-gated. Commitment becomes an optimisation: reuse the last search while
the one-step error stays low, re-search on surprise. **Recommendation: C.** It keeps the arbiter contract and spec §2.7 (control found by calibrated confidence, not assigned), it is the user's "gain or
lose confidence from the outcome" made concrete, and it has a direct precedent (Lee 2014 SPE). B breaks §2.7 by giving the planner a fixed role.

## 4. Hidden assumptions
| Assumption | Why it may fail | Detect | Cheap mitigation |
|---|---|---|---|
| The model predicts the world | it predicts the **perceived candidate set**: the target vanishes at t+1 in 21-25% of transitions for every act, OBSERVE included | presence error by act | model P(present); treat "vanished" as the outcome, not as a label error |
| Ego-motion is learnable | one act moves all slots; step size depends on arousal | per-slot error vs a geometric baseline | include h as input; if it fails, compute ego-motion by the motor rule |
| No new objects | respawn and objects entering view are invisible to a shrinking rollout | value bias vs realised, by depth | depth ≤ 3; the tail value covers "something will appear" |
| One-step error measures model quality | trajectories are nondeterministic (Akka scheduling; same seed pairs only the initial world, p117 notes) | error floor on validation | use error relative to the validation baseline, never absolute |
| Affordance rules are ground truth | contact radius rules and orexin gate shift under prediction error | affordance agreement predicted vs actual scene | soften EAT with P(contact) |
| Value fits in the depth | far food is tens of cycles away; behaviour data contain almost no sustained approach | Q(APPROACH) ≈ 0 offline | TD tail critic, or an option model "approach until contact" |
| Behaviour policy covers the planner's states | one policy (a3_kal + ε 0.15; 36% uniform draws); planner will repeat acts and approach steadily | error stratified by `source` (EPSILON vs others) and by run length | collect a second run with the planner in the loop (Dyna-like) |
| Internal coupling matters | in this simulator it is mostly constants; a per-act mean table may equal the model | Δh error vs a (act, target type, contact) mean table | report the table as baseline; the model must earn its keep |
| Data are representative | gray apples are 40% of percepts, starvation-dominated lives | per-type error, per-hunger-bin error | reweight or stratify; state it in the paper |

## 5. Consequences for the plan
- **Reuse:** the a6 collection data (no new run needed for the offline check); §0 premises and the split of `jepa-worldmodel-training.md` (trials 1-6/7/8,
  K rules, sleep-row lag); `HomeostaticValue`; the arbiter's Estimate/`planner_q/se/sigma` columns; the EMA/baseline idea of `prediction_error_monitor.md`.
- **Obsolete:** `docs/plans/jepa-worldmodel-training.md`; "The model" and stage 2 of `jepa-planner-species-model.md` (per-object predictor + cost head);
  the per-object parts of `jepa-planner-details.md`; `ml/jepa/model.py` variants and `train.py` `critic_loss` (hand-written targets);
  `ml/scripts/prepare_dataset.py`; the July Java path `WorldModelEngine.predictEmotionalCost` / `WorldModelFilter`; latent MSE in `prediction_error_monitor.md`.
- **First experiment (offline, no Java):** build whole-scene transitions from `decision_percepts` + `decision_steps` (train 1-6, validate on 7). Report,
  against copy-last-state and a per-(act, type, contact) mean-Δh table: per-slot distance/bearing error on persisting slots, presence AUC (EAT on food
  separately), Δh error per drive, 2- and 3-step rollout error, and affordance agreement (Jaccard of afforded (act, object) sets, EAT availability
  above all) between the predicted and the actual next scene. Pass = beats both baselines on geometry and presence, ties or beats on Δh.

## 6. Decisions (2026-12-05, with the researcher)
| # | Question | Decision |
|---|---|---|
| 1 | Predict features directly, drop the latent and the JEPA label | **Yes.** The observation is already a resolved feature set. The model is a *structured world model*; a JEPA on egocentric pixels is a possible later project. |
| 2 | Integration C (every-cycle prediction error inflates the planner's SE) | **Deferred.** A deep topic of its own (predictive processing, precision weighting); the first planner is a plain third controller (option A). No evidence base yet beyond the neuroscience literature. |
| 3 | How to value far objects | **Open.** Leaning to the planner's own dynamics: roll APPROACH forward until predicted contact, then EAT (an option rollout). Not episodic memory (it would mix signals, spec §2.7). To be checked offline (5- and 10-step rollout error). |
| 4 | Ego-motion and new objects | **Ego-motion only, never predict unsensed objects.** Keep the slots extensible: predators and prey later need a velocity or the previous frame per slot. |
| 5 | Scope | **No deadline.** The 2026-12-31 target of the Q4 plan is dropped; this is careful research first, understanding before publishing. No "pilot" framing. |

**Expectancy.** What makes a creature approach a far apple is the expectation of a reward. In this design that expectancy is the planner's rolled-out value of the option (discounted expected drive reduction), so no separate module is needed for *choice*. Its other two jobs, the error between expected and actual outcome (reliability, deferred in 2) and vigor / motivation, are open. **The neuromodulatory layer (dopamine, serotonin, orexin, endocrine) is not used:** it was tried, did not work, and is marked for removal (issue #140). The classic architecture modelled expectancy top-down without dopamine.

**Next step (no Java, no cluster):** the offline experiment of §5: whole-scene transitions from the collected data, against copy-last-state and the per-(act, type, contact) mean table.

**Fixed requirement (researcher, 2026-12-09): the model predicts the whole scene.** Planning in this architecture needs the next *scene* (what remains, where, what is afforded, how the drives moved) to chain actions; a model of part of the perception cannot be searched. The whole-scene output is therefore not a design variable and no comparison may be used to decide whether to keep it. The independent review (`docs/reports/a6_review_opus.md`, F1) suggests deciding "whether a neural whole-scene model is needed at all": that suggestion is **declined**. The cross-object context inside the model (the mean of the other slots) is a separate, smaller question: it is ablated only to describe what the model uses, and a per-slot learner is kept only as a reference for the accuracy that is attainable, always predicting every slot of the scene.
