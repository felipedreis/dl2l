# Report: re-collection of the scene-model data after the vision fix (a6_collect2)

Recipe `docs/experiments/a6_collect2_recipe.md` · Spec `experiments/a6_collect2.yml` · Image `ghcr.io/felipedreis/dl2l:sha-44ecb99` on CCAD · Data `ml/data_a6_collect2`, HF `a6_collect2/` · Checks `analysis/diagnostics/a6_collect2_checks.py` (raw output `a6_collect2_checks_output.txt`). 24 trials (3 food densities x seeds 20500-20507), 5 creatures each, 1,438,360 decisions. Read 2026-12-17. The `a6_approach` run (same image, seeds 20100-20107) is collected but not read yet.

## Purpose
Produce the scene-model training data in the corrected world (issue #141: the detector used to report only part of the objects in the vision cone and smell disk) and with the sense / executed-entry log.

## Assumptions
Design of `a6_collect` unchanged (a3_kal, exploration 0.15, transition log, 60-minute cap, three food densities); new seeds; train 20500-20505, validation 20506, offline test 20507 (closed). Descriptive reading only; no pass/fail rule.

## Hypothesis
None: the run tests nothing. The questions D1-D5 are read.

## Results
| # | Result |
|---|---|
| D1 | All 24 trials have every table; `decision_steps` = `arbitration_decisions` rows in 24 of 24; `target_rank` is never unknown or pointing at another object (0 of 1,438,360) |
| D2 | The detector reports **100%** of the in-cone objects (4,338,644 of 4,338,644, eye open) and of the in-smell-disk objects (3,960,874 of 3,960,874). Sight entries seen again by sight next cycle: **43.9%** (old code: 27-28%) |
| D3 | Entries: SMELLING 3,960,621, SEEING 3,876,750, TOUCHING 214,200, self 23,652. 20.6% of (object, cycle) groups have more than one entry, almost all different senses (SEEING+SMELLING 1,105,412; with TOUCHING 177,357; the same sense twice about 25,000). Successor of an (object, sense) entry in the next cycle: SMELLING one 97.7% (none 2.3%); SEEING one 43.8%, none 56.1%; TOUCHING one 55.9%, none 44.1%; **several: 0.03% of entries** (1,731 of 8,017,825) |
| D4 | Train decisions at hunger >= 4 / >= 6: dense 16.3% / 4.4% (628,280 decisions), mid 22.9% / 7.3% (286,460), sparse 28.9% / 9.8% (223,960). Smallest (object, action) cell: EAT on red apple, 4,392 decisions. Creature lives (cycles, mean, min, max): dense 19,392 (5,520-62,100), mid 9,086 (4,780-51,240), sparse 7,482 (5,200-17,520); the old collection: dense 96,455, mid 27,042 |
| D5 | Against `a6_collect` (5,298,812 decisions): WANDER 23.4% (31.4%), AVOID 18.6% (13.8%), SLEEP 18.2% (27.0%), APPROACH 16.2% (12.7%), OBSERVE 15.5% (11.5%), ESCAPE 5.4% (1.2%), EAT 2.6% (2.5%). Objects eaten: cactus 27.4% (6.1%), aloe 22.3% (15.2%), gray apple 20.4% (35.2%), green 15.6% (22.7%), red 14.2% (20.8%). Creatures die of hunger (hunger at its maximum 7.0 at the last cycle) in both; tedium is also at its maximum at the last cycle in the new data (6.9) and about 1 in the old |

## Analysis
- The fix does what it should in production runs: every object inside the cone and the smell disk is reported.
- The corrected world is harder for the classic arbiter: creatures live 3-5 times shorter and eat cactus 4.5 times as often (share of eaten objects). Cactus smell used to be reported 16% of the time, so plants were rarely perceived; the cause of the change in behaviour is **not tested here**.
- Hunger coverage is higher than in the old data (a consequence of the shorter lives).
- A same-sense successor is unambiguous when it exists (several matches: 0.03%); what is missing is the next entry itself for 56% of sight entries (they leave the cone or the eye closes), so the label rule for the next scene concerns missing successors, not ambiguous ones.
- The data volume is 3.7 times smaller than the old collection (1.4 million decisions).
