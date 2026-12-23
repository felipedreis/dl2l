# Recipe: how much of v4's discovery came from the window length?

Epic #139 · Written 2026-12-11, **before any run** · Follows the researcher's objection that `v3 + phase` hands the model the period (it is dropped from the table, kept as a labelled prior in the files) and leaves v4's 24-cycle window as the only row that found the hunger rhythm itself. The window length of 24 was chosen after the period (20) was known. This tests how much that choice mattered.

## Question
Does the window model still find the hunger step when the window is **shorter than the period (8 cycles)** and when it is **much longer (48 cycles)**?

## Rows
v4 as it is (small transformer over the creature's own last W cycles of act and drive change, nothing about 20 given), W = 8, 24 (exists), 48. Same data, split, loss, optimiser, 12 epochs, last-epoch checkpoint, seeds 0, 1, 2; the W = 24 rows are the three existing v4 runs. New: 6 trainings. Evaluation is the one of `a6_scene_comparison_recipe.md` (validation trial 7 only, per creature, paired intervals, seed ranges); rows compared: `v3`, `v4` (W = 24), `v4_w8`, `v4_w48`. Trial 8 stays closed.

## Expected, written now
- **W = 8** does not find the hunger steps: it can see whether a step happened in the last 8 cycles but not how long ago beyond that, so the share caught stays far below v4's 90% (my guess: under 30%).
- **W = 48** finds them about as well as W = 24 (within the seed range, because it also covers the period).
- Tedium on WANDER: no clear dependence on the window length.

## Reading
Same rule as before: a difference is detectable only if the creature-level 95% interval excludes 0 and it exceeds the seed range. If W = 8 fails and W = 24 and 48 succeed, the prior in v4 is only "the window is at least as long as the rhythm", not the period itself; if W = 8 also succeeds, the window length was not the reason. No rows are added or changed after seeing the results.
