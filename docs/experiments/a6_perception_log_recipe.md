# Recipe: log the sense of every perceived entry and the entry the creature acted on (A: train on the entries as they are read)

Epic #139 · Written 2026-12-17, **before any code or run** · Follows the duplicated-perception finding (`docs/plans/a6-planner-in-creature.md`, the Java scene bug) and the researcher's decision (A): the scene model is to be trained on exactly the entries the creature reads at runtime, not on a deduplicated version.

## Why this is needed first
The candidate set is one `Perception` per sensory stimulus of the tick window, in arrival order (`SensoryCortex` makes one `ProprioceptiveStimulus` per visual, touch or smell stimulus, state SEEING / TOUCHING / SMELLING; `PartialAppraisal` turns each into a `Perception` and drops the state). The same object therefore appears several times (17% of logged cycles). To train on the entries as they are, every entry needs a defined next-cycle successor and the executed target must be one entry. The log has neither: no sense, and only the target object's id.

## What changes (logging only; the creature's behaviour does not change)
- `Perception` carries the `InteractionState` (null for the self entry and for entries built elsewhere), set in `PartialAppraisal`.
- `decision_percepts` gets a column `sense` (SEEING, TOUCHING, SMELLING or null). The existing `rank` already is the arrival order (the list is built in arrival order).
- `decision_steps` gets a column `target_rank`: the rank of the entry the executed act used (-1 if none).
- Old data stay readable by the Python code (it names its columns). A raw Arrow dump written before this change cannot be re-extracted with the new SQL.

## What is read after a short local pilot (descriptive)
| # | Question |
|---|---|
| L1 | The columns are there; `target_rank` points at the entry whose object id equals `target_key`, in every decision |
| L2 | Duplicates by sense: how often an object has two entries and which senses they are (SEEING+TOUCHING, SEEING+SMELLING, the same sense twice, other) |
| L3 | Pairing: for each (object, sense) entry, how often the next cycle has exactly one entry of the same object and sense, none, or several (this decides the successor rule for training; no rule is fixed before this is read) |
| L4 | Touch entries: distance and angle are the hard-coded 0 and 0; whether the contact flag agrees with the other sense entries of the same object |

## Not decided here
The successor rule for entries that have several or no match, the new models, and the collection run (`a6_approach` with this logging) are decided after L1-L4, with the researcher.
