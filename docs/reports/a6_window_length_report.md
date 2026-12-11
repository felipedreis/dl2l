# Report: how much of v4's discovery came from the window length? (validation trial 7, 15 creatures)

Epic #139 · Pre-registration: [`docs/experiments/a6_window_length_recipe.md`](../experiments/a6_window_length_recipe.md) (committed before any run, run as written) · Code: `analysis/diagnostics/a6_scene_compare.py --only v3,v4,v4_w8,v4_w48` · Data: `docs/reports/figures/a6_window_length/results.json`
Trial 8 stays closed. Same model, data, split, loss and 12 epochs as v4; only the number of past cycles the transformer reads changes (8, 24, 48), three seeds each. Numbers are means over the 15 validation creatures; `*` = a detectable difference from v3 (paired interval over creatures excludes 0 and the difference exceeds the seed range).

**In short.** The window has to be long enough to see the previous hunger step. With **8 cycles** (shorter than the 20-cycle rhythm) the model finds **1%** of the hunger steps, like v3. With **24** it finds **90%**, with **48** it finds **97%**. So the prior inside v4 is only "look back at least as far as the rhythm", not the period itself; nothing says 20. The scene gains (which objects stay, afforded actions) appear already at 8 cycles. Longer windows cost some tedium accuracy.

| | nothing changes | v3 (one step) | window 8 | window 24 (v4) | window 48 |
|---|---|---|---|---|---|
| Hunger steps caught | 0 | 0 | 0.01* | 0.90* | **0.97*** |
| Hunger error, non-eating cycles | 0.0015* | 0.0026 | 0.0026 | 0.0008* | **0.0007*** |
| Hunger error, squared | 4.1e-4* | 5e-5 | 5e-5* | 2e-5* | 2e-5* |
| Sleep drive after a SLEEP | 0.0064* | 0.0019 | 0.0025* | 0.0008* | **0.0007*** |
| Hunger error over 3 steps | 0.0075* | 0.0099 | 0.0088 | 0.0050* | 0.0054* |
| Tedium on WANDER | 0.0356* | **0.0012** | 0.0016 | 0.0022* | 0.0022* |
| Does the object stay (AUC) | n/a | 0.949 | 0.952* | 0.952* | 0.952* |
| Afforded sets agree after 3 steps | 0.650* | 0.854 | 0.859* | 0.861* | 0.860* |
| Distance of other objects | 2.44 | 2.46 | 2.43* | 2.43 | 2.44 |

Seed ranges: hunger steps caught: window 8 0.0115 to 0.0120, window 24 0.901 to 0.903, window 48 0.963 to 0.972. Tedium on WANDER: window 8 0.0010 to 0.0024 (wide), window 24 0.0021 to 0.0022, window 48 0.0021 to 0.0023, v3 0.0011 to 0.0013.

## The expectations written beforehand
- **Window 8 does not find the steps** (guess: under 30%): confirmed, 1%.
- **Window 48 finds them about as well as 24:** **not as written**: it finds more (97% against 90%, outside the seed ranges), probably because it sees two previous steps and not one.
- **Tedium shows no clear dependence on the window:** partly: window 8 sits between v3 and the longer windows with a very wide seed spread, windows 24 and 48 are alike (0.0022). The cost in tedium appears with the transformer and long windows; it is not explained by the window length alone.

## Reading and limits
- **What the window length decides.** Below the rhythm the model cannot find it; above it, it can, and more history helps. I did not test windows near the period (for example 16 or 20), so the exact threshold is unknown. The window of 24 was chosen after the period was known; this test shows that choice was not critical above the period, but a window that happened to be shorter than 20 would have missed the rhythm.
- **Not learned from nothing.** The model still needs the creature's own record of recent cycles as input (a window), which is a design choice; what it is not told is the period.
- **The scene gains do not need the long window.** Which objects stay and the afforded actions improve already with 8 cycles, so most of that comes from history longer than one step, not from the rhythm.
- **Limits:** 15 validation creatures; one training recipe; window 8 has a wide seed spread on tedium; the far-object and far-near tests were not repeated.
