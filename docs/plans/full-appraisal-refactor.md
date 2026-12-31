# FullAppraisal refactor

Base: b66c409. Pure refactor: no behaviour change.

## Goal

`FullAppraisal` (931 lines) must keep only the component's job: receive messages and run the cognitive
cycle in order. Everything it does inside a step moves to a helper object that the component owns.
Helpers run on the component's thread only and are never shared between actors.

## Responsibilities found, pattern for each

| Responsibility (today) | Pattern | Target class | Why |
|---|---|---|---|
| Affordance rules and contact distance (public statics, used by `planner`, `ml`, `arbiter`) | Pure function utility | `creature.common.Affordances` | Domain rules, not appraisal. Removes the dependency of `ml`/`planner`/`arbiter` on an actor component. |
| Build the filter chain or the arbiter in `preStart` | Factory (builds the existing `ActionSelector` Strategy) | `ActionSelectionFactory` -> `ActionSelection` record | Construction is a third of the class and runs once. Seeds are derived here with the same labels. |
| Cached tonic levels | Value holder | `TonicLevels` | Three readers: filter modulation, orexin gate, internal state. |
| Candidate set (disabled actions, orexin gate) | Extract class | `CandidateActions` | One rule set, also used by the shadow models. |
| JEPA internal state vector | Extract class | `InternalStateEncoder` | Self-contained, becomes unit-testable. |
| Focal drive | Extract class with an immutable result | `DriveFocus` -> `FocusReading` | Replaces the fields `focalDrive`, `cycleLevels`, `cycleFocusEvents`. |
| One cycle's selection inputs and result | Immutable parameter object | `CycleSelection` record | Replaces the `cycle*` fields that pass data between methods. |
| Planner replaces the arbiter's pick | Adapter around `ScenePlanner` | `PlannerArm` | Holds the pending decision until its rows are written. |
| Approach commitment | Extract class (small state machine) | `ApproachCommitment` | Own state and own random stream. |
| Sleep episode, hysteresis gate, cholinergic batches, onset and wake | Extract class | `SleepRegulator` | All users of the sleep episode state in one place. |
| Action -> motor command | Extract class, `switch` on the enum | `MotorProgram` | Own random stream (wander). |
| Tedium (deprecated) | Extract class, moved as is | `TediumRegulation` | Stays `@Deprecated`, same behaviour. |
| Messages to the episode buffer | Extract class with an immutable result | `ArbiterReporter` -> `ArbiterReport` | Separates sending from persisting. |
| Persisted rows | Collecting parameter (one batch, appended in a fixed order) | `DecisionJournal`, `TransitionRows` | Keeps the single atomic batch (#84) and owns the sequence counters. |

`FullAppraisal` keeps the order of the cycle as plain, readable calls, and the setters.

New package: `br.cefetmg.lsi.l2l.creature.components.appraisal`. `FullAppraisal` stays where it is, with the
same class name (persisted as `componentClass`, and used by the logger and the harness).

## Patterns rejected

- **Chain of responsibility for the action overrides** (planner, commitment, sleep gate). The sleep gate
  runs after the memory write and the tedium message, so it is not in the same chain. A chain of two
  links with different inputs would hide an order that matters. Explicit calls are clearer.
- **State pattern for sleep** (Awake / Asleep classes). Two states and one counter. A class per state is
  more code than it removes.
- **One class per action for motor commands** (Command / Strategy). Each branch is one to five lines. The
  `switch` over the enum stays.
- **Observer for persistence**. There is one consumer and the row order is fixed.
- **Template method / component subclasses** (for example `ArbiterAppraisal extends FullAppraisal`).
  Inheritance; the options combine freely.
- **New interfaces** for the helpers. Each has one implementation.

## What must not change

- Order of the cycle: tick decision cycle, select, planner, commitment, short-term memory, tedium, sleep
  gate, arbiter messages, sleep update, effector command, persistence, memory-decision row.
- Seed labels `wander`, `commit`, `planner`, `arbiter`, `affordanceFilter`, `memoryFilter`,
  `randomFilter`, and the order of draws.
- Stimulus id allocation order (tedium, cholinergic, cortical).
- Rows, batch boundaries, and messages to other components.

## How preservation is checked

1. `FullAppraisalCharacterisationTest` is written and run on the unchanged code first.
2. It uses the in-process harness and injects scripted `EmotionalStimulus`, `NeuromodulatorState` and
   `EndocrineState` into `FullAppraisal`. It does not use `tick()`, because `PartialAppraisal` weights
   metabolism and circadian phase by wall-clock time, so a trace through it is not exact.
3. A journal records, in one interleaved sequence, every message to the effector cortex, homeostatic
   regulation, memory consolidator, valuation and BD (with batch boundaries), and every call on the memory
   system. UUIDs, wall-clock times and measured latencies are blanked.
4. Scenarios cover: legacy chain; full filter chain with memory, tendency, neuromodulation and orexin;
   disabled actions; arbiter with approach commitment and sleep hysteresis; episodic arbiter (A3/A5);
   planner (v3, v6); shadow models; world-model filter.
5. The expected value is a SHA-256 of each journal. The full journals are written to
   `target/characterisation/` for diffing.
6. Scenarios that run a neural model are asserted only on the recording platform (macOS aarch64), because
   floating-point results of the models can differ between CPUs. They are skipped elsewhere.
7. `mvn -q -o package` passes (baseline 1080 tests).

Test-support change: `TestingCreature` gets an optional journal and passes a real `MLServiceExtension`
when the `WORLD_MODEL` filter is enabled (today it always passes null).

## Found while verifying (not changed here)

`ActionProbabilityFilter.filter` walks a `HashMap` keyed by `WorldObjectType` enums. Enum hash codes differ
between JVMs, so with two or more object types in view its random draws go to the targets in a different
order from run to run. A run with the `AFFORDANCE` filter is therefore **not** replayable from its seed.
This is true of the code before the refactor. The characterisation scenarios that use `AFFORDANCE` show one
object per scene at most. Fixing it (for example a `LinkedHashMap`) changes behaviour and belongs in its
own change.
