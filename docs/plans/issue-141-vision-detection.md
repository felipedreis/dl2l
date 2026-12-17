# Issue #141: vision and smell detection test the cone edge only; query box flipped

Plan written before any code change. Evidence: `docs/investigations/a6_perception_vanishing.md`.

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
   definition that contains the old reports as a subset and keeps smell for fruits unchanged.
2. The issue asks for objects that only cross the edge to remain reported; a centre-in-sector rule
   would drop them.
3. The 10-segment arc polygon of the old test lies inside the true arc, so every object the old test
   reports (given the box let it through) also overlaps the true sector: corrected is a superset of
   legacy. A unit test checks this.

## The fix

New code in `physics/`:
- `PerceptionSector` (record: centre, radius, gaze bearing in degrees in world coordinates,
  opening in degrees; opening >= 360 means a full disk). Methods: `containsPoint`,
  `overlapsCircle(cx, cy, r)` (distance from the centre to the sector <= r; distance = 0 inside,
  otherwise the minimum of the distances to the two radii and to the arc), `overlapsPolygon(xy[])`
  (a vertex inside the sector, the apex inside the polygon, or a polygon edge crossing a radius or
  the arc), `overlaps(Shape)` and `boundingBox()` (exact axis-aligned box of the sector: apex, both
  arc ends and every axis direction inside the angular span). Built from an `Arc` with
  `PerceptionSector.of(Arc)` (gaze bearing = -(startAngle + opening/2)) and from the smell `Circle`
  with `PerceptionSector.disk(Circle)`.
- `PerceptionGeometry` enum, the setting:
  - `SECTOR` (default): candidates = centres inside the union of the vision-sector box, the smell
    disk box and the old 65-px square, grown by the largest object radius (`WorldObjects` max of
    `FruitType`/`PlantType` radii, 15), so every object whose body overlaps a field is a candidate
    whatever the gaze; vision and smell use `PerceptionSector.overlaps`.
  - `LEGACY_EDGE_CROSSING`: today's `getBoundingBox()` and `intersects` calls, unchanged.
  - Body and mouth tests are the same call in both modes.
- `CollisionDetectorActor` calls `settings.getPerceptionGeometry()` for the candidate area and for
  the vision/smell tests.

## Setting (reproducibility)

`simulation.perceptionGeometry = "sector"` (default, also written into `src/main/resources/simulation.conf`)
or `"legacyEdgeCrossing"`, parsed in `Simulation.java` into the `PerceptionGeometry` enum
(`getPerceptionGeometry()`), unknown values rejected. It is a world/physics setting, not a learning
one, so it sits at `simulation.*` like `reposition`, not under `learningSettings`. The detector already
receives the `Simulation` object, so nothing else has to carry it.

**Effect of the default change:** every existing `simulations/*.conf` and every `experiments/*.yml` that
does not set the key runs with the corrected detection from this commit on: all arbiter A0-A5 arms,
p84/p97/p117 (Kalman), the a6 collection and planner confs, everything. To reproduce an earlier result
add `simulation.perceptionGeometry = "legacyEdgeCrossing"` to a copy of its conf (existing confs are
not edited here). Old images (tags before this change) keep the old behaviour anyway.

## Tests (written first, run red on the old code)

- `PerceptionSectorTest`: an analytic point-in-sector check written in the test (angle within half
  the opening of the gaze, distance within the radius), compared against the detector's vision and
  smell decisions through `PerceptionGeometry.SECTOR`, for creature positions, the 8 gaze directions
  (axes and diagonals) plus off-axis ones, openings 50/100/150 and the smell radius; thousands of
  sampled points: every point-like object analytically inside must be reported; objects whose body is
  clearly outside (distance to the sector > radius + 1) must not; objects whose body only crosses the
  edge must be reported; triangles (plants) and circles (fruits); y-flip cases (gaze up/down).
- Candidate-area test: every object overlapping a field has its centre in the candidate box, every gaze.
- A test that runs the same sampled scenes through the detector actor path (`CollisionDetectorActor`
  logic factored into a static `detect(...)` helper that returns which stimuli would be sent),
  fails on the old path.
- Legacy: `CreatureGeometryTest`'s rectangle tests move under `LEGACY_EDGE_CROSSING` (they call the
  legacy candidate area), plus a test that the legacy mode still misses an object at the centre of
  the cone (the old behaviour, pinned) and a superset test (legacy reports imply sector reports).
- Settings: parsing default/explicit/invalid value.

## Logging (off by default; under `transitionLoggingEnabled`)

Per tick, a `perception_queries` row: creature, query tick (a counter in `CreatureActor`), decision
cycle at send (`memory.currentDecisionCycle()`), position, gaze bearing, start angle, opening, eye open
(opening >= 50), smell radius, geometry mode, and the ids the detector reported for vision and smell,
and, computed over all objects in the world, the ids whose body overlaps the cone / smell disk.
Path: `CreaturePositioningAttr` carries the query tick and the cycle (additive fields); the detector,
only when the simulation's `transitionLoggingEnabled` is on, sends one `DetectorReport` stimulus to the
Eye after the per-object stimuli of that query (same sender, same receiver: ordered); the Eye persists
it (the Eye ignores unknown stimuli today, and the report changes no perception). Follows the
`decision_percepts` pattern: state class, `TableSchemas`, `tables.py`, golden/round-trip tests.

## Debugging runs (not experiments; one at a time, <= 10 min, 1 creature, no upload)

Conf `simulations/issue141_<mode>.conf` = `a6_collect_mid.conf` (standard creature, transition log on)
with one creature, a 6-minute cap and `perceptionGeometry` set; specs `experiments/issue141_legacy.yml`
and `experiments/issue141_sector.yml`, same seed, `upload: {enabled: false}`, data in
`ml/data_issue141_<mode>`. Measures, with a script `analysis/diagnostics/issue141_perception_checks.py`:
1. share of in-cone objects (body overlap, eye open) that the detector reported, per query;
2. share of SEEING entries of cycle t seen again at t+1 (`decision_percepts`; investigation: 28%);
3. lag: for which k the ids reported for the query sent at decision cycle c best match the SEEING
   entries of cycle c+k (expected k = 2 in this numbering, reported, not changed).
