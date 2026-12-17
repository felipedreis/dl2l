# Issue #141: vision and smell detection test the cone edge only; query box flipped

Plan written before any code change, revised the same day when the researcher dropped the legacy
switch (see "No legacy switch"). Evidence: `docs/investigations/a6_perception_vanishing.md`.

## What the code does today (re-checked on this branch)

- `CollisionDetectorActor.checkCreatureCollisions` (lines 117-144) queries the quad tree with
  `CreatureGeometry.getBoundingBox()` and then, per candidate, tests
  `body.intersects` (Touch), `visionField.intersects` (Luminous -> Eye), `mouth.intersects`
  (Mechanical -> Mouth) and `olfactoryField.intersects` (Smell -> Nose).
- `Arc` (the vision field and the mouth) does not override `intersects`, so slick's
  `Shape.intersects` runs (`Shape.java:474-546`): a segment-against-segment crossing test. It
  never tests containment. An object wholly inside the cone is not reported.
- `Circle.intersects` (the smell disk) is a true overlap test against another `Circle` (fruits),
  but falls back to the edge-crossing test for a `Polygon` (plants, triangles), `Circle.java:95-119`.
- `QuadTree.query` returns objects whose **centre** lies in the query rectangle (`QuadTree.java:104-120`).
- `getBoundingBox()` (`CreatureGeometry.java:76-97`) picks one of four rectangles by the quadrant of
  `startAngle + opening/2`, assuming y grows upward. `Arc.createPoints` draws with `y = cy - R sin`,
  and `Arc.startAngleFor` negates the bearing, so in world coordinates the cone is centred on the
  bearing `atan2(dy, dx)` with y growing downward. Example: gaze bearing -90 deg (towards -y) gives
  arc angle 90 (case 1), whose rectangle covers y in [cy-65, cy+150], the half the creature does
  not look at. Only the 65-px smell square is ever covered on the looked-at side.

## Object geometry, contact, and what "inside" means

- Fruits are slick `Circle`s of radius 10 (RED, GRAY, ROTTEN) or 15 (GREEN). Plants are equilateral
  triangles inscribed in a circle of radius 12 (CACTUS) or 10 (ALOE) (`ObjectGeometry.java:34-80`).
  The quad tree indexes the centre point.
- The Eye and the Nose report the centre's distance and bearing (`Eye.java:39-40`, `Nose.java:34-35`).
- Touch is the body circle (radius 10) intersecting the object, and the mouth arc (radius 10,
  opening 45) intersecting it. Both stay exactly as they are (not part of this fix).

**Definition used by the fix:** an object is in the vision field when any part of its body (its
circle or its triangle) overlaps the closed circular sector with apex at the creature's centre,
radius 150, centred on the gaze bearing, with the current opening. It is in the smell field when
any part of its body overlaps the smell disk. Reasons:
1. The old test already counts body overlap at the edges (an object straddling the edge is
   reported); the old fruit-smell test is already circle-circle overlap. "Any overlap" is the one
   definition that contains the old reports and keeps smell for fruits unchanged.
2. The issue asks for objects that only cross the edge to remain reported; a centre-in-sector rule
   would drop them.
3. The 10-segment arc polygon of the old test lies inside the true arc, so every object the old test
   reports also overlaps the true sector: the fixed test reports a superset. A unit test checks this.

## The fix

New code in `physics/`:
- `PerceptionSector` (record: centre, radius, gaze bearing in degrees in world coordinates, opening in
  degrees; opening >= 360 means a full disk). Methods: `containsPoint`, `overlapsCircle(cx, cy, r)`
  (distance from the centre to the sector <= r; the distance is 0 inside, otherwise the minimum of the
  distances to the two radii and to the arc), `overlapsPolygon(xy[])` (a vertex inside the sector, the apex
  inside the polygon, or a polygon edge crossing a radius or the arc), `overlaps(Shape)` and
  `boundingBox()` (exact axis-aligned box: apex, both arc ends and every axis direction inside the angular
  span). Built from an `Arc` with `PerceptionSector.of(Arc)` (gaze bearing = -(startAngle + opening/2)) and
  from the smell `Circle` with `PerceptionSector.disk(Circle)`.
- `CreatureGeometry.getBoundingBox()` is replaced: the union of the vision-sector box, the smell-disk box
  and the body/mouth reach, grown by the largest object radius (15, GREEN_APPLE; a named constant computed
  from `FruitType`/`PlantType`), so every object whose body overlaps a field has its centre in the box,
  whatever the gaze. New `CreatureGeometry.sees(object)` / `smells(object)` use `PerceptionSector`.
- The detector's per-candidate loop moves into `ObjectDetection.detect(creature, tree)` (one record per
  candidate: touched / seen / mouthed / smelt), so the tests run the detector's exact path. Body and mouth
  keep slick's `intersects` (touch unchanged).
- The old quadrant rectangles and the edge-crossing calls for vision and smell are deleted.

## No legacy switch (researcher's decision, 2026-12-17)

The old behaviour is a bug and is not kept: no setting, no legacy code path. Old results are reproducible
only from git history. **Every experiment run before this fix used the faulty perception**: the
edge-crossing vision test is in the original code (imported in `3dc1cec`, 2022) and the quadrant box since
`9922ac2` (2025-01). That is every spec in `experiments/` (p79, p84, p97, p100-p117 including the arbiter
ladder and Kalman, rotten_fruit, memory_vs_wm, a6_collect/approach/planner/shadow, the perception-log
pilot, smoke and the CI benchmark). `docs/research-diary.md` names the last commit with the faulty detection
(the parent of the fix commit on this branch; `ca89ec0` is the last faulty commit on `feature/a6-planner`).
Tests that encoded the old rectangles (`CreatureGeometryTest`) are replaced by correct ones.

## Commit order

1. plan; 2. logging (adds `PerceptionSector`, used only to log the analytic in-cone set; detection
unchanged); 3. the detector loop moved unchanged into `ObjectDetection` + the new tests (red); 4. the fix
(deletes the old code, replaces the old tests); 5. docs and diary. The before/after runs use commit 3 (old
detection, with the log) checked out in a scratch worktree, and commit 4.

## Tests (written first, run red on the old code)

- `ObjectDetectionTest`: an analytic point-in-sector check and an analytic distance-to-sector written in the
  test, compared with `ObjectDetection.detect` on a real `QuadTree` (candidate query + per-object test), for
  2 creature positions, 10 gazes (4 axes, 4 diagonals, 2 off-axis) and openings 50/100/150, plus the smell
  radius; thousands of placements: every object whose centre is analytically inside is reported; objects
  whose body is clearly outside (more than body radius + 1 px from the field) are not; fruits whose body only
  crosses the edge are reported; plants (triangles) and fruits; far objects straight up/down (the y-flip);
  everything slick's edge-crossing test reports is still reported (superset); touch and mouth unchanged.
- `PerceptionSectorTest`: the analytic class alone (containment, distances, bounding box for every gaze).
- `CreatureGeometryTest`: the quadrant-rectangle tests are replaced by "the box contains the whole cone and
  smell disk, grown by the largest object radius", for every gaze.

## Logging (off by default; under `transitionLoggingEnabled`)

Per tick, a `perception_queries` row: creature, query tick (a counter in `CreatureActor`), decision cycle at
send (`memory.currentDecisionCycle()`), position, gaze bearing, start angle, opening, eye open (opening >= 50),
smell radius, the ids the detector reported for vision and for smell, and, computed over all objects in the
world, the ids whose body overlaps the cone / the smell disk (the analytic truth, via `PerceptionSector`).
Path: `CreaturePositioningAttr` carries the query tick and the cycle (additive fields); the detector, only
when the simulation's `transitionLoggingEnabled` is on, sends one `DetectorReport` stimulus to the Eye after
the per-object stimuli of that query (same sender and receiver: ordered); the Eye persists it (it ignores
unknown stimuli today, and the report changes no perception). Follows the `decision_percepts` pattern:
state class, `TableSchemas`, `tables.py`, golden/round-trip tests.

## Debugging runs (not experiments; one at a time, <= 10 min, 1 creature, no upload)

Conf `simulations/issue141_perception.conf` = `a6_collect_mid.conf` (standard creature, transition log on)
with one creature and a 6-minute cap; specs `experiments/issue141_before.yml` (run from a scratch worktree at
commit 3, old detection) and `experiments/issue141_after.yml` (this branch, fixed), same seed,
`upload: {enabled: false}`, data in `ml/data_issue141_before` / `ml/data_issue141_after`. Measures, with
`analysis/diagnostics/issue141_perception_checks.py`:
1. share of in-cone objects (body overlap, eye open) that the detector reported, per query;
2. share of SEEING entries of cycle t seen again at t+1 (`decision_percepts`; investigation: 28%);
3. lag: for which k the ids reported for the query sent at decision cycle c best match the SEEING entries of
   cycle c+k (expected 2 in the investigation's numbering; reported, not changed).

## Results (debugging runs, 2026-12-17)

Last commit with the faulty detection: `a617887` (run from a `git archive` of it in a scratch directory);
the fix is `14498e9`. Same conf and seed (14100), one creature, 6 minutes, image tags `dl2l:issue141-before` /
`dl2l:issue141-after`. `python3 analysis/diagnostics/issue141_perception_checks.py --base ml/data_issue141_<w>/standard/trial_1`.

| | before | after |
|---|---|---|
| detector queries (eye open) | 10 313 (7 525) | 7 022 (5 867) |
| in-cone objects reported (eye open) | 6 062 / 26 127 = 23.2% | 15 763 / 15 763 = 100% |
| in-smell-disk objects reported | 10 944 / 25 905 = 42.2% | 11 995 / 11 995 = 100% |
| reports outside the field | 0 | 0 |
| SEEING entries seen again at t+1 | 26.9% of 6 086 | 46.3% of 15 408 |
| ids reported by the query sent at cycle c that are SEEING at c+k, k = 0..4 | 23 / 27 / **98.5** / 27 / 23% | 42 / 46 / **96.9** / 45 / 43% |

Lag: the query sent while the decision counter reads c fills the candidate set of cycle c+2, in both runs (not
changed). Retention after the fix, split by the query that fills t+1: object still in the cone, eye open: 96.7%
seen again (7 294 entries); object left the cone (gaze turned or creature moved): 0% (5 985); eye closed: 3.5%
(2 129). Before the fix the same split gave 58.8% / 0% / 1.2%.
