# Investigation: why a seen object vanishes from the next candidate set

This is a debugging investigation, not an experiment. The numbers below come from re-reading existing pilot data and from a geometry probe. None of them are experiment results.

## Question

An object seen in cycle t has a SEEING entry in cycle t+1 only 28% of the time. 77% of the misses are absent from the t+1 candidate set altogether. Two explanations are possible: the object really left the world, or the creature stopped perceiving it. Which is it, and which parts of the perception process are responsible?

## Plan (written before running anything)

1. Read the perception chain in code: collision detector, creature geometry, eye, nose, mouth, sensory cortex, the PartialAppraisal tick buffer, focus emission, world objects and reposition. This should show what decides visibility, how often it is computed and what the fields depend on.
2. Debugging run A (no simulation, no code change). A scratch program (`VisProbe.java`, in the session scratchpad, not in the repo) calls the production classes in `target/l2l-2.0.0-SNAPSHOT-wd.jar` unchanged: `CreatureGeometry`, `Arc`, `QuadTree`, `ObjectGeometry` and slick's `intersects`. It places one creature at a fixed point. It runs 12 headings × 3 openings (50/100/150°). It places one object (RED_APPLE, GREEN_APPLE, CACTUS) every 2 px and 2° up to 200 px and ±90°. For each placement it applies exactly the detector's test (bounding-box query, then `visionField.intersects`, then `olfactoryField.intersects`) and compares the result with "the centre is inside the cone/disk". This should show which positions inside the cone the detector reports.
3. Re-read the pilot data (`ml/data_a6_perception_log_pilot`, read-only). Check whether the data carry the signature found in step 2, check the timing lag, and check whether vanished objects come back or were eaten.
4. Only if steps 1-3 left the main question open: add logging and run a local simulation. **Not needed and not done.** No source file was changed and no simulation was run.

## What was checked

The code is cited by file:line on the branch `feature/a6-planner`. Data: one 15-min trial with 5 creatures, 95,883 decisions, and 50,685 (creature, cycle, object) SEEING events with a next cycle on record.

## Findings

### 1. How the stimuli are produced

| Step | What happens | Tag |
|---|---|---|
| Cadence | `CreatureActor.tick()` runs on a 1000/30 ms scheduler (`CreatureActor.java:261-266`). It sends a `CognitiveTick` to PartialAppraisal and then one `CreaturePositioningAttr` (position, vision start angle/opening, olfactory radius) to the detector (`CreatureActor.java:386-389, 401-422`). Nothing else sends it (comment at `:485-494`). So there is **one detector query per tick**. | [verified in code]. Data: body_states spacing is 33.0 ms for all 5 creatures [verified in data] |
| Detector | `checkCreatureCollisions` (`CollisionDetectorActor.java:117-144`) runs `QuadTree.query(geom.getBoundingBox())` and then, for each candidate: `visionField.intersects` → LuminousStimulus to the Eye, `mouth.intersects` → Mechanical to the Mouth, `olfactoryField.intersects` → Smell to the Nose, `body.intersects` → Touch to the Body (Body ignores it, `Body.java:30`). | [verified in code] |
| Eye | Drops every LuminousStimulus while the opening is < 50 (SLEEP sets 0). Otherwise it emits a VisualStimulus with the true distance and bearing (`Eye.java:33-51`). There is no cone or range test in the Eye: the detector alone decides. | [verified in code] |
| Nose / Mouth | The Nose turns every Smell into an Olfactory stimulus with the true distance and angle (`Nose.java:28-37`). The Mouth turns a Mechanical stimulus into a TouchStimulus (`Mouth.java:40-44`), which the SensoryCortex records at distance 0, angle 0 (`SensoryCortex.java:38-42`). | [verified in code] |
| Buffer | With tick gating, PartialAppraisal appends everything that arrives to `perceptBuffer`. On a CognitiveTick it appraises the whole buffer and clears it (`PartialAppraisal.java:105-114`). The candidate set is therefore the union of what arrived in the window. In practice that is one detector reply: only 34 of 50,688 (cycle, object) SEEING keys occur twice in a cycle. | [verified in code]; [verified in data] |

### 2. The detector's visibility test misses most of the cone (main finding)

- **The vision test is edge-crossing only.** `Arc` does not override `intersects`, so it uses slick `Shape.intersects` (`src/main/java/org/newdawn/slick/geom/Shape.java:474-546`). That method returns true only if an edge of one polygon crosses an edge of the other. An object lying wholly inside the cone, touching neither radial edge nor the 150-px outer arc, is not reported. `Circle.intersects` has proper circle-circle and circle-rectangle tests, but it falls back to edge-only for other shapes (`Circle.java:95-119`). So the smell of fruits works, while the smell of plants (triangles) is edge-only too. [verified in code]
- **The query box covers the wrong vertical half.** `CreatureGeometry.getBoundingBox()` (`CreatureGeometry.java:77-97`) picks the quadrant from the arc angle. Its rectangles assume y-up, but the arc is drawn with y flipped (`Arc.java:49-74`, `startAngleFor` at `:33-36`). When the gaze points mostly up or down, the far part of the cone lies outside the box. The existing `CreatureGeometryTest` encodes these rectangles, so the tests pass. [verified in code]

Probe results (run A, production classes). The table shows the share of in-cone placements that the detector reports.

| Object | opening 50 | 100 | 150 |
|---|---|---|---|
| RED_APPLE | 39% | 28% | 21% |
| GREEN_APPLE | 49% | 36% | 29% |
| CACTUS | 39% | 27% | 22% |

| RED_APPLE, distance band | 0-20 | 20-40 | 40-60 | 60-80 | 80-100 | 100-120 | 120-140 | 140-150 |
|---|---|---|---|---|---|---|---|---|
| reported | 88% | 42% | 25% | 14% | 8% | 5% | 4% | 35% |

- At 40-130 px with opening 100, an object within ±30° of the gaze line is **never** reported. Objects at 40-60° from the line are always reported, because those lie on the radial edges.
- With the object dead ahead at 70-150 px, the box contains it 100% of the time at gaze 0°/180°, 7% at ±60°/±120°, and 0% at ±90°.
- Inside the olfactory disk, fruits are smelled 100% of the time and CACTUS only 16%. [verified by probe]

The same signature appears in the pilot data [verified in data]:
- **SEEING distances are bimodal.** There are 7,087 entries at 140-150 px and 3,064 at 150-160 px (outer-arc crossings). There are 4.9-5.8k per 10 px below 50 px. The middle range is thin: 1.4-1.5k per 10 px at 70-130 px. Uniform scattering in a cone would increase with distance.
- **Seen objects sit on the cone edges.** Take cycles whose gaze was set by an OBSERVE two cycles earlier (opening 150, gaze = target bearing). The seen objects at 40-130 px are at |angle − gaze| = 60-90° in 2,361 of 2,394 cases, and 0-50° in only 14 cases. Lags 1 and 3 show no such pattern (see point 4 below).
- **Far sightings depend on gaze direction**, as the box flip predicts. In the same set, sightings at 130-170 px and within ±52° of the gaze number 0.41 per cycle with a horizontal gaze and 0.04 per cycle with a vertical gaze (|sin| ≥ 0.8).
- **Smell persists for fruits but less for plants.** Fruits persist 96% of the time and plants 82%.

**Consequence:** whether an object is "seen" depends on whether a cone edge happens to cross it at that tick. Any small turn or step changes this. Moving forward toward an object (APPROACH aims the gaze at it) puts it on the gaze line, where it cannot be reported at mid range. [verified in code + data; the per-event split between turn, step and box is not separable from current logs, see below]

### 3. Focus, sleep and a two-cycle lag

- **Focus values per action.** FocusStimulus comes from `EffectorCortex.java:37-40` using `produceCortical` (`FullAppraisal.java:697-751`). Each action sets:

  | Action | Gaze | Opening |
  |---|---|---|
  | APPROACH | target bearing | 50-150 by distance |
  | EAT | target bearing | 50 |
  | OBSERVE | target bearing | 150 |
  | AVOID | target + 45° | default max(150·efficiency, 50) |
  | ESCAPE | target + 180° | default |
  | WANDER | current ±random | default |
  | SLEEP | current | 0 (eye closed) |

  The Eye stores these values on the creature (`Eye.java:60-65`). Smell radius is fixed at 65 (`CreatureActor.java:142`, Constants:33). [verified in code]
- **TOUCHING targets reset the gaze.** A TOUCHING target carries angle 0, so an act on it turns the gaze to bearing 0 (+45° for AVOID, +180° for ESCAPE). This happened in 954 AVOID, 919 EAT, 774 ESCAPE and 1,208 WANDER decisions; WANDER ignores the angle. [verified in code + data; effect on vanishing not quantified]
- **Lag.** The reply to the query sent at tick k fills the buffer of cycle k+1. That query carries the field set by decision k−1, because decision k runs after tick k. So **the candidate set of cycle t+1 is perceived with the gaze, opening and eye state chosen by decision t−1.** [verified in code]
  - In the data, SEEING retention from t to t+1 is 2.7% when decision t−1 was SLEEP, against 41% after WANDER, 33% after OBSERVE and 24% after APPROACH.
  - The table below splits retention by whether decisions t−1, t and t+1 were SLEEP (T = SLEEP, F = not). Only t−1 matters.

  | t−1, t, t+1 | Retention |
  |---|---|
  | F, F, F | 37% |
  | F, T, F | 27% |
  | T, F, F | 3.8% |
  | T, T, F | 0% |

  The edge-angle result in point 2 holds at lag 2 only. [verified in data]
- **Share of misses explained by a closed eye.** Of the 36,484 misses, 8,690 (24%) follow a SLEEP at t−1. The remaining 27,784 occur with the eye open. [verified in data]

### 4. Do objects leave the world?

- **Objects do not move.** Fruit and Plant actors never send a new position. `WorldObject` registers its position once in `preStart` (`WorldObject.java:33-35`). [verified in code]
- **Eating removes an object, and reposition creates a new one.** Eating removes a fruit or an aloe. Cactus is permanent. The object's parent removes it from the detector (`Fruit.java`, `Plant.java`; `Holder.java:261-309`). With `reposition = true, repositionDelaySeconds = 0` (`simulations/arbiter_a0.conf`, inherited by `a6_collect_mid.conf`), the manager spawns a new object with a **new id** at a random position (`SimulationManager.java:98-127`). A vanished id therefore never comes back through reposition. [verified in code]
- **The world wraps for creatures but not for the detector.** The world is toroidal for creatures (`CreatureActor.setPosition`), but the detector and the distances are not, so 15 entries show distances >1500. [verified in code + data; negligible]
- **Data.** Of the 36,484 misses:
  - 94% are seen again by the same creature.
  - 4.3% never reappear in any sense.
  - 1.7% are objects that were eaten (by anyone) and never re-perceived. That is an upper bound on "really left the world". 681 objects were eaten in total.
  - Gaps to the next SEEING:

  | Gap (cycles) | Share |
  |---|---|
  | 2 | 17% |
  | 3 | 11% |
  | 4-5 | 12% |
  | 6-10 | 15% |
  | 11-30 | 22% |
  | 31-100 | 12% |
  | >100 | 5% |
  | never | 6% |

  [verified in data]

**Answer:** the vanishing is almost entirely the creature's perception process, not the world.

## What remains unknown

- **How the ~27.8k eye-open misses split** between (a) the edge-only test as the creature turns or steps, (b) the box flip, (c) leaving the 150-px range or the cone, and (d) gaze snaps from TOUCHING targets. The current logs have no per-tick gaze or position aligned with `cycle`. `body_states` has positions but no cycle column; its row count (95,688) is close to, but not exactly, the decision count. Eye state (`EyeState`) is persisted but not extracted to a table. [unverified]
- **Whether the lag is always exactly 2.** The detector reply can occasionally land in cycle k instead of k+1, or two ticks can coalesce. The 34 duplicate keys suggest this is rare, but it is not measured. [unverified]
- **Whether plants are also missed by the Mouth** (the arc is also edge-only) and how this affects TOUCHING. [not checked]

## What would settle it

These are logging-only additions, not done here:
- per cycle, the positioning attribute actually sent (position, start angle, opening, olfactory radius, tick id)
- the list of object ids the detector reported for that tick, with the box/edge outcome

With those logs, each miss can be replayed through the probe and attributed to (a)-(d) exactly.

## Changed files

None. No source, conf, spec or data file was modified. The only artifacts are this document and scratch files outside the repo (the probe and a DuckDB working file in the session scratchpad). Because no code changed, `mvn -q -o test` was not run.

## Resolution (issue #141, 2026-12-17)

Fixed: vision and smell now report every object whose body overlaps the cone / smell disk, and the query box
covers the whole cone for every gaze (`docs/plans/issue-141-vision-detection.md`, results there). With the new
`perception_queries` log the open questions above are answered for one creature: the detector reported 23% of
in-cone objects before the fix and 100% after; the lag is exactly 2 cycles; after the fix the remaining
next-cycle misses are objects that left the cone (gaze or position change) and a closed eye.
