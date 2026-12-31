# Plan: pain recovery on the cognitive clock

Status: **plan, awaiting approval.** No code is changed by this document.
Branch: `fix/a6-planner-measurements`. Follows `docs/reports/a6_v7_cactus_note.md` and `docs/reports/a6_v7_deep_dive.md` (the v7 study is closed;
this is a new study with its own recipe).

Labels used below: **[code]** read in the source, **[data]** measured by me on `ml/data_a6_planner_v7_arbiter` (read only; the replay script
is in section 11), **[report]** taken from a report and not measured again.

## 1. Purpose and problem

Pain must follow the creature's clock, like hunger and sleep pressure. It does not.

- A tick starts every cognitive cycle: `CreatureActor.java:275` (30 per second, `Constants.TARGET_CYCLE_HZ`, `Constants.java:154`) and
  `CreatureActor.java:402-405` send a `CognitiveTick` to `PartialAppraisal`. **[code]**
- Hunger and sleep pressure use real elapsed time. `PartialAppraisal.tickMetabolicPacemaker` (`PartialAppraisal.java:199-214`) computes
  `cycleEquivalent = dt * TARGET_CYCLE_HZ` and sums it. It sends one batch each `HOMEO_BATCH_SIZE` = 20 cycles (`Constants.java:251`,
  `PartialAppraisal.flushMetabolicBatch`, line 360). **[code]**
- Pain recovery has no clock. `HomeostaticRegulation.onReceive` calls `triggerImmuneResponseIfNeeded()` after every message batch (line 74).
  When pain is above `PAIN_IMMUNE_THRESHOLD` (0.2, `Constants.java:78`), the method sends `AnalgesicStimulus(min(PAIN_IMMUNE_RATE, pain - 0.2))`
  to itself (lines 269-275; `PAIN_IMMUNE_RATE` = 0.005, `Constants.java:80`). That message makes a new batch, which calls the method
  again. The loop runs at computer speed. **[code]**
- The comment in `Constants.java:54-68` (issue #85) says the per-cycle rates are safe because one cycle happens once per tick. For pain
  this is false. **[code]**
- Effect on the data: the loop writes a BASELINE row in `drive_outcomes` for every step. In the v7 test data, 1,627,572 of 1,669,547 rows (arbiter)
  and 5,639,470 of 5,721,478 rows (planner) are such rows. That is 10.2 and 31.2 rows for each cognitive cycle. **[data]**
- Effect on behaviour **[report]**: a cactus bite (+0.7) is gone in about 25 ms, less than one cycle. The rise is visible at the next decision
  in 34% of cactus EAT decisions in the training data and 12% in the planner test. The planner bites in 24.5% of its decisions with a cactus in
  contact, the arbiter in 0.7%. These numbers depend on computer load. I did not measure them again.

Pain facts, checked **[code]**: floor 0.18 and cap 7 (`Emotion.setLevel`, `Constants.java:82-83`); pain is not lethal
(`EmotionalSystemActor.DRIVES` has only hunger and sleep); contact +0.3 and bite +0.7 and aloe -0.5 (`PlantType.java:4-5`); contact pain goes
`Mouth.java:40-50` -> `NociceptiveStimulus` with null action; bite pain comes from `Plant.java:28-33`; recovery stops at 0.2 (`HomeostaticRegulation.java:271-272`).

## 2. What in the problem statement is different

1. **Contact pain is not one event per touch.** `CollisionDetectorActor.java:143` sends a `MechanicalStimulus` each time the detector
   answers a position query while the mouth overlaps the object. `CreatureActor.tick` sends one query per tick (line 405). In the data, the
   median gap between contact events is 69 ms (arbiter) and 40 ms (planner); 42% and 54% of the gaps are 40 ms or less. A touch (events with
   gaps of 200 ms or less) has a median of 3 events (arbiter) or 6 events (planner), a 90th percentile of 9 or 18, and a maximum of 96 or 110.
   Inside a touch there are 15.3 (arbiter) and 18.4 (planner) contact events per second, that is +4.6 and +5.5 pain per second of touch.
   **[data]** This is a second pain source that is not on the creature's clock, and it decides what rate can work (section 4).
2. **Contact pain is recorded as BASELINE.** The contact row has action null, so `persistDriveOutcome` writes `action = BASELINE`
   (`HomeostaticRegulation.java:136-137`). It keeps `object_type = CACTUS`. The recovery rows have `object_type` null and `d_pain < 0`.
   Hunger and sleep drift rows have `d_pain = 0` (8,016 rows in the arbiter data, which is 160,320 cycles / 20). To select contact events use
   `action = 'BASELINE' and object_type = 'CACTUS' and d_pain > 0`. **[code, data]**
3. Everything else in the problem statement is as stated. I did not measure again: the speed of "6 steps per ms", the 34% and 12%, the 24.5%
   and 0.7%, and the aloe counts (616 of 46,384; 0 of 542).

## 3. The change

### 3.1 Remove the loop
Remove the call at `HomeostaticRegulation.java:74` and the method at lines 267-275 (in clock mode; see section 5 for the old mode).
`HomeostaticRegulation` then sends no message to itself.

### 3.2 Who accumulates and sends
`PartialAppraisal` owns the creature's clock reading, so it sends the recovery.

- `tickMetabolicPacemaker` already computes `cycleEquivalent`. Keep the value in a field for the cycle.
- In `runCognitiveCycle` (`PartialAppraisal.java:131-146`), **after** `buildEmotionalStimulus` has read the levels, send one recovery message
  for this tick: `AnalgesicStimulus(id, nextStimulusId(), rate * cycleEquivalent, null, null)` to `creature.homeostatic()`.
  The class already says "Null for passive pain decay" (`AnalgesicStimulus.java:9-11`), so no new class is needed.
  Recovery is sent once per cycle, not once per 20 cycles, so that it is smooth.
- Order: the decision at tick k reads the level before the recovery message of tick k exists. So the decision always sees the level
  before this tick's recovery. A bite that arrives before tick k+1 is seen in full at decision k+1 (0.9 after a bite from 0.2).
  This is deterministic. It does not depend on computer load.
- Send filter: send only when `emotionalSystem.getLevel(PAIN) > PAIN_IMMUNE_THRESHOLD`. This read is the same kind as the sleep read in
  `releaseOrexin` (`PartialAppraisal.java:~246`) and may be one cycle old. It only decides whether to send. It never sets a level. Without
  the filter, each creature sends 30 messages per second that do nothing, and each message writes a `ChangeStimulusState` and an
  `InternalDynamicState` (`HomeostaticRegulation.java:61-65`). Cost of a stale filter: a bite that lands just after the read is recovered one
  tick later. The lost recovery is at most one tick of rate. Accept this.

### 3.3 Who applies the threshold
`HomeostaticRegulation` owns the level, so it clamps (`handleAnalgesic`, line 210). New rule, for a passive message (`action == null`):
`effective = min(delta, max(0, pain - PAIN_IMMUNE_THRESHOLD))`. For a message with an action (aloe, `Plant.java:37`) the rule stays
`min(delta, max(0, pain))`, so aloe can still take pain down to the floor 0.18. The 0.2 threshold then lives in one place, and a stale send
filter cannot push pain below 0.2.

### 3.4 Extra and late ticks
The amount is `rate * dt * 30`, so the sum depends on elapsed time, not on the number of ticks. A late tick sends a larger amount. Two ticks
close together send two small amounts. No cap on dt: the owner clamp limits the effect, and a pause of one second recovers 30 cycles' worth,
as hunger does. The first tick comes at 5 s or later (`CreatureActor.java:275`) with a large dt; pain is at the floor then, so nothing is sent.
Test with a clock seam (section 7).

### 3.5 Pain switched off
With `simulation.activeEmotions` without pain, `EmotionalSystemActor.regulate` keeps the level (lines 60-66) at 0.18. The send filter
never passes, so no message is sent. If a message arrived, the owner clamp gives 0. No extra code is needed. A test makes sure (section 7).

### 3.6 Actor rules
Messages stay immutable (`AnalgesicStimulus` has final fields). No shared mutable object is added. The recovery is one more message
from one component to its neighbour, like the adrenergic batch. The mailbox (`ComponentMailbox`) merges queued messages into one list;
`onReceive` handles the list in order and takes one before/after snapshot for each message (`HomeostaticRegulation.java:56-66`). A bite and a
recovery in one list therefore give two rows, in arrival order. The clamp makes the order safe.

### 3.7 Persisted rows and readers
- `drive_outcomes`: one BASELINE row per recovery message, at most one per cycle with pain above 0.2. Today the rows are 10.2 (arbiter) and
  31.2 (planner) per cycle **[data]**. The table gets smaller, and so does the BDActor load. The schema does not change (`TableSchemas`,
  `scripts/dl2l_data/tables.py:66-76`). Recovery rows are still not sent to the episode buffer, because `action == null`
  (`HomeostaticRegulation.java:131-134`).
- Sum rule: the sum of `d_pain` over all rows still equals the final minus the initial pain
  (`DriveOutcomeTest.summed_k_matches_the_total_change_in_each_drive`).
- Old and new data are not comparable in row count. Any script that counts BASELINE rows must say which mode made the data.

Every other user, found by search (`PAIN_IMMUNE_*`, `AnalgesicStimulus`, `BASELINE`, `drive_outcomes`):

| Place | Use | Effect |
|---|---|---|
| `Constants.java:54-80` | the constants and the #85 comment | keep both constants; correct the comment |
| `HomeostaticRegulation.java:74, 113-140, 210, 267-275` | the loop, the row writer, the handler | changed as in 3.1 and 3.3 |
| `Plant.java:37`, `Mouth.java:55-57` | aloe `AnalgesicStimulus` with action EAT | not affected |
| `scripts/dl2l_data/tables.py:66-76, 444-451` | schema of `drive_outcomes`, `cycle_outcomes` | no change |
| `analysis/diagnostics/a6_collect_checks.py:42-45`, `a6_collect_pilot_checks.py:24-58` | filter `action <> 'BASELINE'` | not affected |
| `analysis/experiments/a6_planner_v7_arbiter.py:47, 138-139` and `a6_planner_v6_arbiter.py` | EAT rows; `d_pain > 0` by object type | not affected (contact rows stay) |
| `analysis/diagnostics/a6_v7_deep_dive.py:53`, `a6_v7_cactus_probe.py`, `kalman_operant_replay.py:89-90`, `a6_planner_single_checks.py:28` | EAT rows and per-cycle joins | not affected (I read only the lines found by search) |
| `ml/` | no use of `drive_outcomes` found | none |
| docs: `docs/plans/issue-100-drive-outcome-vector.md:29,39,52`, `issue-79-decouple-biological-clock.md:84,328`, `decouple-perception-from-heartbeat.md:391`, `testing-creature.md:232` | describe immune decay as baseline drift | add a note; do not rewrite |

Pain level readers that see a different level after the change: the `EmotionalStimulus` drive snapshots (`PartialAppraisal.java:~366`), the
satiety signal, `FocusTracker`, the planner input H (`ScenePlanner.java:117`, order hunger, sleep, pain, tedium) and the dominant-emotion
rule (`LearningSettings.java:60` maps pain to ESCAPE, AVOID, WANDER). I did not check which arms use the tendency filter.

## 4. The rate (decision for the researcher)

Unit: pain per nominal cycle (1/30 s), applied by elapsed time. Three rates:

| | 0.005 per cycle (now) | 0.02 per cycle | 0.05 per cycle |
|---|---|---|---|
| Where the number comes from | `Constants.java:80` | same value as `TEDIUM_IDLE_RATE` (`Constants.java`, 2.0e-2), 4 times faster | same value as `TEDIUM_OBSERVE_RATE` and `TEDIUM_WANDER_RELIEF` (5.0e-2), 10 times faster |
| One contact (0.3), from 0.2 | 60 cycles, 2.0 s | 15 cycles, 0.5 s | 6 cycles, 0.2 s |
| One bite (0.7), from 0.2 | 140 cycles, 4.7 s | 35 cycles, 1.2 s | 14 cycles, 0.47 s |
| Pain at the next decision after a bite (from 0.2) | 0.90 | 0.90 | 0.90 |
| Pain at the 10th decision after the bite | 0.855 | 0.72 | 0.45 |
| Share of the bite still present after the 10 plan steps (`plannerDepth = 10`, `simulations/a6_planner_v3.conf:6`) | 93% | 71% | 29% |
| Break-even: mean input per cycle that this rate can remove | 0.005 | 0.02 | 0.05 |

The present loop is not a rate: it removes a bite in about 25 ms **[report]**, and it depends on computer speed.

Real event rates, measured on the two arms (30 creatures each; `drive_outcomes`) **[data]**:

| | arbiter | planner v7 |
|---|---|---|
| creature-seconds | 5,290 | 5,969 |
| contact events (+0.3), per second | 4.91 (25,955 events) | 7.19 (42,901) |
| touch onsets (gap over 200 ms), per second | 1.11 (5,883) | 0.87 (5,213) |
| bites (+0.7), per second | 0.096 (505) | 3.66 (21,845) |
| aloe events, per second | 0.013 (67) | 0.018 (108) |
| mean pain input per cycle, scenario A (every contact event counts) | 0.051 | 0.157 |
| mean pain input per cycle, scenario B (contact counts once per touch) | 0.013 | 0.094 |

Break-even is the mean input per cycle (0.3 x contact rate + 0.7 x bite rate, divided by 30). Pain cannot stay low on average if the rate is
below it. Bursts need more than the mean.

Replay of the recorded events with each rate (method in section 11). Share of decisions with pain above 0.205, above 2, and at the cap 7;
median / 95th percentile / maximum of the pain at the decisions. Scenario A uses all events as recorded. Scenario B keeps only the first
contact event of each touch.

| arm, scenario | rate | median / p95 / max | above 0.205 | above 2 | at 7 |
|---|---|---|---|---|---|
| arbiter, recorded (old loop) | - | 0.20 / 0.20 / 1.31 | 0.09% | 0% | 0% |
| arbiter, A | 0.005 | 6.97 / 7.00 / 7.00 | 87.4% | 85.3% | 15.0% |
| arbiter, A | 0.02 | 6.82 / 7.00 / 7.00 | 82.1% | 78.2% | 13.2% |
| arbiter, A | 0.05 | 4.72 / 7.00 / 7.00 | 75.2% | 64.6% | 5.7% |
| arbiter, B | 0.005 | 6.89 / 7.00 / 7.00 | 86.1% | 81.0% | 3.1% |
| arbiter, B | 0.02 | 0.45 / 2.29 / 5.36 | 66.3% | 7.5% | 0% |
| arbiter, B | 0.05 | 0.20 / 0.50 / 2.30 | 27.3% | 0.006% | 0% |
| planner, recorded (old loop) | - | 0.20 / 0.20 / 3.42 | 4.77% | 0.02% | 0% |
| planner, A | 0.005 | 6.98 / 7.00 / 7.00 | 93.0% | 92.2% | 28.2% |
| planner, A | 0.02 | 6.92 / 7.00 / 7.00 | 87.8% | 84.6% | 27.3% |
| planner, A | 0.05 | 6.72 / 7.00 / 7.00 | 80.8% | 77.2% | 24.7% |
| planner, B | 0.005 | 6.97 / 7.00 / 7.00 | 92.8% | 91.2% | 13.6% |
| planner, B | 0.02 | 6.84 / 7.00 / 7.00 | 87.1% | 83.1% | 12.6% |
| planner, B | 0.05 | 6.40 / 7.00 / 7.00 | 79.2% | 74.1% | 10.1% |

Check of the replay: a replay of the old loop (continuous recovery of 30 pain per second, from the report) gives pain above 0.205 in 1.5% (arbiter)
and 9.1% (planner) of decisions, against 0.09% and 4.77% recorded. The replay is rough for the old loop. The maximum agrees in size
(1.20 against 1.31; 3.10 against 3.42).

What the numbers say:

1. All three rates give the same pain at the next decision after a bite (0.90). The design, not the rate, makes the rise always visible.
   The rate decides how long it lasts: 0.2 s to 4.7 s.
2. Only the arbiter, with contact counted once per touch, stays stable, and only at 0.05 (max 2.3) or, with high peaks, at 0.02 (max 5.4).
3. In scenario A, no listed rate keeps pain below the cap for either arm. Contact adds +4.6 to +5.5 pain per second of touch, and
   the highest rate removes 1.5 per second. A touch of 2 s reaches the cap at any listed rate. The size of the contact input, not the rate
   of recovery alone, decides this. **This is the second question for the researcher (section 8, Q2).**
4. The planner bites 3.66 times per second in its present behaviour. The bites alone give 2.56 pain per second, more than 0.05 can remove
   (1.5 per second). The break-even for the planner is 0.094 (B) to 0.157 (A) per cycle.

**Limit of the replay.** It replays events that happened under the old, instant recovery. With a slow recovery the creature feels the pain
and its behaviour changes: it may leave the cactus, or the pain may take the focus (`FocusTracker`) or the action set (`LearningSettings.java:60`).
The real event rates would change in an unknown direction. The replay shows the load on the recovery; it does not predict the pain the
creatures would have. It also uses the intended event sizes (0.3, 0.7, -0.5), and it counts ticks from `behavioural_efficiency` times.
The highest pain in the test data is 3.4. The training data (`a6_collect4`, trials 1-7) reaches 7, but only 2.3% of its decisions have pain
above 0.5, so model v7 saw little of high pain.

**Recommendation (the decision is yours).** Start with 0.05 per cycle. It is the only listed rate with a stable arbiter in scenario B, and a
bite still has 29% left at the end of a 10-step plan, so the plan can see it. Run 0.02 as a second condition in the pilot, because it keeps 71%
of the bite visible. Do not choose a rate before you decide Q2: with contact as it is now, the rate alone cannot prevent a pain of 7.

## 5. Setting to reproduce old results

Recommend two settings in `LearningSettings`, read from the simulation config like `tickGatedCognition` (`LearningSettings.java:83`, javadoc near
line 761: it exists "so that the baseline arm can run from the same build"):

- `painRecoveryOnClock` (boolean, default **false** = the old loop). The old code stays in `HomeostaticRegulation` behind this flag.
- `painRecoveryRate` (double, per nominal cycle, default `Constants.PAIN_IMMUNE_RATE`).

Why: (a) every old simulation config reproduces the old behaviour without edits; (b) the new study can run the old loop and the new
recovery in one build, as arms of one experiment, and this makes the comparison fair; (c) the rate becomes a condition, so the pilot can
compare 0.02 and 0.05 without a new build. Cost: `LearningSettings` has a chain of long constructors (lines 223-304) that needs two more
parameters. Other way: no setting, and pin old runs to an old image tag (`CLAUDE.md`, "Container Images & Versioning"). It is cheaper, but the
two modes cannot be arms of one experiment. The flag can be removed after the study, or the default flipped, by a later decision.

## 5b. Contact pain once per touch (decided: Q2)

Setting `contactPainOncePerTouch` (boolean, default **false** = pain at every detector reply, as now). It is separate from
`painRecoveryOnClock`, so each effect can be tested alone. The three settings (`painRecoveryOnClock`, `painRecoveryRate`,
`contactPainOncePerTouch`) go in one immutable record `PainSettings`; `LearningSettings` holds it. Rate must be finite and above 0.

- `Mouth` owns the decision, because it creates the `NociceptiveStimulus` (`Mouth.java:40-50`). It keeps, for each plant id, the time of the
  last `MechanicalStimulus`. A contact starts a new touch when there is no earlier contact with that id, or the gap is **more than** 200 ms.
  Named constant with a comment: 200 ms is the gap of scenario B of the replay.
- **Every** contact refreshes the time, also the contacts that give no pain. Only a new touch sends the passive pain.
- Per plant id, not over all plants: the creature can move from one cactus directly to another. The replay used one gap over all cacti,
  so the real effect differs a little from scenario B.
- `TouchStimulus` to the sensory cortex still goes out for every contact (perception does not change). Bites (`activePain`) and aloe do not change.
- Entries older than the gap are removed, so the map stays bounded. The state is private to the component; no shared mutable object.
- Time comes through a `LongSupplier` seam (default `System::nanoTime`), the same pattern in `Mouth` and `PartialAppraisal`, so tests use fake time.
- `Mouth` needs the settings. It is wired in `CreatureActor.componentFactories` like the other components. The one-argument constructor stays
  for tests.

## 6. Consequences

- Both arms change: the arbiter feels pain through its focus tracker and the value `V(K|H) = d(H) - d(H+K)` with H* = 0.18
  (`docs/plans/issue-101-homeostatic-value.md`). The deficit `d` is an L2 norm, so a high pain lowers the value of relief from hunger.
  The K of the bite itself is the same as before, because recovery rows are not sent to the episode buffer (`action == null`).
  I did not check the arbiter code further.
- A new collection is needed. The old data, the trained planner model and its gates stay as they are and are not comparable. A new
  model version must be trained on data with the new pain; the old model was trained with pain near 0.2 in almost all rows. Then a new test is needed. Never delete earlier models, code or data. Name the new things as new versions.
- The new study needs its own recipe in `docs/experiments/` before any run, with the hypothesis, the arms (old loop, 0.02, 0.05; arbiter and
  planner) and the sample size.
- Persistence load falls (section 3.7).
- A pain at the cap for long times may stop the creature from eating if pain takes the focus. I did not verify this for the arms of v7.

## 7. Tests (deterministic only)

New tests:

1. `HomeostaticRegulation`, direct injection of a passive `AnalgesicStimulus`: from 0.90 with delta 0.05 the level is 0.85; from 0.22 with delta
   0.05 it is 0.20 (clamp); from 0.20 and from 0.18 it does not change and writes no row with `d_pain != 0`.
2. Aloe is not clamped at 0.2: `AnalgesicStimulus(0.5, EAT, ALOE)` at pain 0.9 gives 0.4; at 0.19 it gives 0.18.
3. No loop in clock mode: inject a `NociceptiveStimulus` of 0.7, call `processUntilQuiescent`; the level is exactly 0.90. In old mode the level
   is at most 0.205.
4. `PartialAppraisal` with a time seam (a package-private `LongSupplier` for `System.nanoTime`, default `System::nanoTime`): with fake time and
   pain at 0.9, a tick after 1/30 s sends delta `rate`; after 2/30 s it sends `2 * rate`; at pain 0.2 it sends nothing.
5. Order: the `EmotionalStimulus` of the decision after a bite shows 0.90; the next one shows `0.90 - rate`.
6. Same sum for different tick spacing: one tick of 100 ms and three ticks of 33.33 ms give the same total delta (tolerance 1e-9).
7. Pain off (`ActiveEmotions` without pain, pattern of `ActiveEmotionsFunctionalTest.java:36`): level stays 0.18, no recovery message.
8. Rows: with N recovery messages, `drive_outcomes` has N BASELINE rows with `object_type` null and the sum of `d_pain` equals the level change
   (extend `DriveOutcomeTest`).

Existing tests that change:

- `TestingCreatureTest.cactus_collision_raises_pain_and_immune_response_decays_it` (lines 146-167) checks the loop (`PAIN_IMMUNE_THRESHOLD +
  PAIN_IMMUNE_RATE`). It stays as the old-mode test. A clock-mode twin uses `harness.tick()`.
- `DriveOutcomeTest.passive_pain_without_an_action_is_baseline` (lines 66-82): the first row is still BASELINE; update the comment about
  "immune decay" in line 77.
- `EmotionalSystemActorTest` lines 44-76 copy the formula and read `PAIN_IMMUNE_*`. They do not test the component. They break only if a constant
  is renamed or removed. Keep the names.
- Cover the change but need no edit: `HomeostaticRegulationTest` (pain does not change with metabolic drift, lines 41-53),
  `DriveOutcomeTest.summed_k_matches_the_total_change_in_each_drive`, `TransitionLoggingFunctionalTest` (line 135 skips BASELINE),
  `ActiveEmotionsFunctionalTest`, `ArbitrationFunctionalTest` (sets pain to 6.0 by hand), `FullAppraisalCharacterisationTest` (check that its
  recorded output does not include pain recovery; not verified).

## 8. Questions for the researcher (decided)

- **Q1. Which rate?** Decided: pilot with 0.05 and 0.02 later, so the rate is a setting (`painRecoveryRate`).
- **Q2. Contact pain.** Decided: one pain event for each touch (section 5b).
- **Q3. Default of the new settings.** Decided: the defaults keep the old behaviour.

## 9. Out of scope (separate questions)

- The plan value hides short pain: `sum of d(H) - d(H+K)` cancels a pain that rises and falls inside a plan (`a6_v7_cactus_note.md`, section 3).
  A slower recovery lowers this effect, but does not remove it.
- Why creatures stay near a cactus (stays of thousands of cycles, `a6_v7_deep_dive.md`).
- Contact pain per tick (Q2) is in the plan as a question, not as a change.
- Any change to the tedium or sleep rates.

## 10. Order of work

1. Researcher answers Q1 and Q2 and approves this plan. **Stop. No code before this.**
2. Write the recipe `docs/experiments/pain_recovery_clock_recipe.md` (hypothesis, arms, sample, stop rules).
3. Tests 1-3 and 7-8 first (they fail), then the owner clamp (3.3) and the settings (section 5) with the old loop behind the flag.
4. `PartialAppraisal` recovery, the time seam and tests 4-6.
5. Update the `Constants.java` comment and add notes to the docs in the table of 3.7.
6. `mvn test`, then `mvn package`. Run `graphify update .`.
7. One local mini-run with UI on (project rule), then a pilot of the arms, then the new collection, new model training, and the new test.
   Java changes go through a pull request.

## 11. Replay method and script

Script: `analysis/diagnostics/pain_recovery_replay.py`
(run: `python3 -I analysis/diagnostics/pain_recovery_replay.py ml/data_a6_planner_v7_arbiter`). It reads only `drive_outcomes`, `behavioural_efficiency` and `decision_steps`,
with duckdb.

1. Per creature: the tick clock is the sorted `behavioural_efficiency` times. Decision k uses tick k (`decision_steps` has one row per cycle;
   the table has a few more clock rows than decisions at the end).
2. Events: contact = `BASELINE`, `CACTUS`, `d_pain > 0` (+0.3); bite = `EAT`, `CACTUS`, `d_pain > 0` (+0.7); aloe = `EAT`, `ALOE`, `d_pain < 0` (-0.5).
   Intended sizes are used, not the clamped recorded ones.
3. At each tick: apply the events with time up to the tick (floor 0.18, cap 7), **sample** the pain (this is the decision), then recover
   `rate * dt * 30`, never below 0.2, with dt from the clock times (first tick: 1).
4. Scenario B drops every contact event whose gap from the previous contact event is 200 ms or less.
5. The old-loop check recovers continuously at 30 pain per second after every event.

Not verified: the speed of the old loop in other runs; behaviour under the new pain; and whether the
rows count in the other analysis scripts use negative BASELINE pain rows (I checked only the lines found by search).
