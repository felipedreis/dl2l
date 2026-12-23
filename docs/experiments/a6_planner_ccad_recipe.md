# Recipe: the planner pilot on CCAD, five creatures and one creature (portability and speed)

Epic #139 · Written 2026-12-17, **before the run** · Spec `experiments/a6_planner_ccad.yml` · Data `ml/data_a6_planner_ccad`, HF `a6_planner_ccad/` · Plan `docs/plans/a6-planner-in-creature.md`.

## What and why
The local pilots (`a6_planner_pilot`, runs 1-3) are repeated on CCAD with the image from the preview branch (DJL 0.31.0 / libtorch 2.5.1 on x86; only tested on the Mac and an aarch64 container so far), each with five creatures and with one creature in the simulation. The same three arms (arbiter, planner v3, planner v4) in the same world, seed 20300 and 12-minute cap as the local pilot. This is a portability and speed check and a first look at what the creature count changes; it is **not the planner experiment** (one trial per arm, seed 20300 is the seed the planner's rules were tuned on).

## What is read (descriptive)
| # | Question |
|---|---|
| C1 | Does it run on CCAD x86: planner rows at every decision, no inference failure in the logs |
| C2 | Speed: fresh-plan time (mean, median), cycles per creature in the cap, per arm and creature count; against the local numbers (v3 121 ms, v4 791 ms, 5 creatures) |
| C3 | What one creature changes: cycles, plan time, share of cycles that keep a plan, replan reasons, EAT per 1,000 cycles, objects eaten, hunger reached |
| C4 | The arbiter arm in the same settings (exploration 0.15, not the classic 0.03) is the reference only for speed and for what the planner does; nothing about which is better |

## Known before running
Since the local pilots the Java scene has one slot per object (the first of duplicates in the logged candidate sets), fixed by the real-scene parity test; the earlier planner pilots ran with duplicated slots in about 17% of cycles, so their behaviour numbers are from a malformed scene part of the time.

## Not decided here
Whether the planner is better; v3 against v4; anything about the planner experiment itself (single-creature design is the next step, with its own recipe).
