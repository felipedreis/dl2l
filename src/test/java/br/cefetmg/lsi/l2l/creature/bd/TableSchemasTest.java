package br.cefetmg.lsi.l2l.creature.bd;

import br.cefetmg.lsi.l2l.common.SequentialId;
import br.cefetmg.lsi.l2l.world.FruitType;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Golden-parity test for {@link TableSchemas}. The 22 ported tables are checked against the
 * table/column-list shape they replaced (the former {@code ParquetBackend.TABLE_COLUMNS} +
 * {@code DEHYDRATOR} switch, {@code BDActor.tableFor()}'s switch, and
 * {@code PersistenceExtension.Impl.TABLES} - see docs/plans/arrow-ipc-write-path.md, W1). Their
 * expected shape below is transcribed from that code (still visible in git history at the commit
 * before this file was added) - a change there should be treated as a real schema change, not a
 * routine test update.
 *
 * <p>Tables added since the port are listed separately in {@link #ADDED_SINCE_PORT} and appended
 * after the ported block, so "we deliberately added a table" and "the ported schema drifted" stay
 * distinguishable failures.
 */
class TableSchemasTest {

    /** The 22 tables transcribed from ParquetBackend. This block must never change. */
    private static final List<String> PORTED_TABLE_ORDER = List.of(
            "change_stimulus_state", "stimulus_state", "creature_state", "emotional_state",
            "internal_dynamic_state", "eye_state", "object_seen_state", "mouth_interactions_state",
            "nose_state", "object_smelt_state", "chosen_action_state", "body_state",
            "behavioural_efficiency_state", "regulation_batch_stat", "engram_state",
            "sleep_episode_state", "consolidation_episode_stat", "consolidation_batch_stat",
            "memory_trace_stat", "expectancy_state", "neuromodulator_state_log", "endocrine_state_log");

    /**
     * Tables added after the port, appended in {@code buildAll()} so the ported block above stays
     * contiguous. Growing this list is a deliberate schema change; changing
     * {@link #PORTED_TABLE_ORDER} is a regression.
     */
    private static final List<String> ADDED_SINCE_PORT = List.of(
            "action_probability_state", "memory_decision_state", "drive_outcome_state", "episode_return",
            "run_info", "arbitration_decision_state", "operant_update_state", "episodic_engram",
            "decision_steps", "cycle_outcomes", "decision_percepts", "scene_predictions", "planner_values",
            "perception_queries");

    private static final List<String> EXPECTED_TABLE_ORDER =
            Stream.concat(PORTED_TABLE_ORDER.stream(), ADDED_SINCE_PORT.stream()).toList();

    /** Non-"id" column names, in order, per table - mirrors ParquetBackend's old TABLE_COLUMNS. */
    private static final Map<String, List<String>> EXPECTED_COLUMNS = expectedColumns();

    private static Map<String, List<String>> expectedColumns() {
        Map<String, List<String>> columnsByTable = new LinkedHashMap<>();
        columnsByTable.put("change_stimulus_state", List.of("componentclass", "time", "key", "sequential"));
        columnsByTable.put("stimulus_state", List.of("stimulusclass", "type", "componentkey", "stimulusseq",
                "changestimulusemitted_id", "changestimulusreceived_id"));
        columnsByTable.put("creature_state", List.of("borntime", "deadtime", "gender", "father_key", "father_sequential",
                "mother_key", "mother_sequential", "creature_key", "creature_sequential"));
        columnsByTable.put("emotional_state", List.of("apathy_arausal", "curiosity_arausal", "fear_arausal",
                "fertility_arausal", "hunger_arausal", "pain_arausal", "sleep_arausal", "stress_arausal",
                "tedium_arausal"));
        columnsByTable.put("internal_dynamic_state", List.of("changestimulusstate_id", "finalemotionalstate_id",
                "initialemotionalstate_id"));
        columnsByTable.put("eye_state", List.of("finalopening", "finalstartangle", "initialopening", "initialstartangle",
                "changestimulusstate_id"));
        columnsByTable.put("object_seen_state", List.of("angle", "direction", "distance", "type", "key", "sequential",
                "changestimulusstate_id"));
        columnsByTable.put("mouth_interactions_state", List.of("objecttype", "type", "key", "sequential",
                "changestimulusstate_id"));
        columnsByTable.put("nose_state", List.of("key", "sequential"));
        columnsByTable.put("object_smelt_state", List.of("objecttype", "smelltype", "key", "sequential",
                "changestimulusstate_id"));
        // focal_drive: deliberate column added by issue #99 (nullable; null when the flag is off).
        columnsByTable.put("chosen_action_state", List.of("action", "actionselectiontype", "inference_duration_ms",
                "focal_drive", "key", "sequential", "changestimulusstate_id"));
        columnsByTable.put("body_state", List.of("finalx", "finaly", "initialx", "initialy", "speed", "stimulusstate_id"));
        columnsByTable.put("behavioural_efficiency_state", List.of("behaviouralefficiency", "complextask", "numberofobjects",
                "perceivedobjects", "changestimulusstate_id"));
        columnsByTable.put("regulation_batch_stat", List.of("batchsize", "drivestouchedmask", "regulatingcount",
                "samedrivecollision", "changestimulusstate_id"));
        columnsByTable.put("engram_state", List.of("action_type", "creature_key", "cycle_gap", "drive", "drive_level",
                "eligibility", "emotion_delta", "lay_cycle", "object_type", "reinforced_cycle"));
        columnsByTable.put("sleep_episode_state", List.of("creature_key", "duration_ticks", "onset_cycle", "wake_cycle"));
        columnsByTable.put("consolidation_episode_stat", List.of("aborted", "batches_completed", "creature_key",
                "engram_count", "mean_eligibility", "onset_cycle", "std_eligibility"));
        columnsByTable.put("consolidation_batch_stat", List.of("batch_index", "batch_size", "creature_key", "loss",
                "onset_cycle"));
        columnsByTable.put("memory_trace_stat", List.of("creature_key", "engram_count", "groups_consolidated", "onset_cycle"));
        columnsByTable.put("expectancy_state", List.of("action", "creature_key", "cycle", "drive", "drive_level", "expected",
                "mode", "reward", "rpe", "target"));
        columnsByTable.put("neuromodulator_state_log", List.of("circadian_phase", "creature_key", "dopamine", "orexin", "seq",
                "serotonin"));
        columnsByTable.put("endocrine_state_log", List.of("cortisol_tonic", "creature_key", "seq", "stress_level"));
        // Added since the port (issue #84).
        columnsByTable.put("action_probability_state", List.of("action", "creature_key", "cycle", "delta",
                "probability", "reinforced_action", "seq", "target", "time_ms"));
        columnsByTable.put("memory_decision_state", List.of("candidates", "creature_key", "cycle",
                "decided", "engram_window", "object_type", "objects", "returned",
                "runnerup_score", "scored", "seq", "time_ms", "winning_score", "key", "sequential"));
        columnsByTable.put("run_info", List.of("seed", "seed_generated", "trial_id", "started_at", "focus_theta_on", "focus_theta_off"));
        // Issue #100.
        columnsByTable.put("drive_outcome_state", List.of("action", "creature_key", "d_hunger", "d_pain", "d_sleep",
                "d_tedium", "object_type", "seq", "time_ms", "key", "sequential", "changestimulusstate_id"));
        // Issue #110.
        columnsByTable.put("episode_return", List.of("creature_key", "seq", "time_ms", "episode_id", "drive", "close_type",
                "step_cycle", "steps_to_close", "action", "object_type", "distance", "h_hunger", "h_sleep",
                "h_pain", "h_tedium", "g_hunger", "g_sleep", "g_pain", "g_tedium", "bootstrap", "value"));
        // Issue #105: one row per arbiter decision; the controller block is generated from the enum.
        columnsByTable.put("arbitration_decision_state", List.of("creature_key", "seq", "time_ms", "cycle", "focal_drive",
                "efficiency", "affordable_controller", "candidate_count", "deciding_controller", "n_consulted",
                "source", "n_tied_at_max", "chosen_action", "chosen_object_type", "chosen_q", "chosen_se",
                "chosen_sigma", "best_q", "best_se", "best_sigma", "runnerup_q", "runnerup_se", "runnerup_sigma",
                "executed_action", "executed_object_type", "executed_source", "executed_q", "executed_se",
                "executed_sigma", "operant_conf", "operant_q", "operant_se", "operant_sigma", "operant_basis",
                "episodic_conf", "episodic_q", "episodic_se", "episodic_sigma", "episodic_basis", "planner_conf",
                "planner_q", "planner_se", "planner_sigma", "planner_basis", "novelty_bonus",
                "h_hunger", "h_sleep", "h_pain", "h_tedium", "executed_target_key"));
        // Operant table (A2), per outcome.
        columnsByTable.put("operant_update_state", List.of("creature_key", "seq", "time_ms", "cycle", "object_type", "action",
                "sample", "n", "q", "se", "sigma", "q_prior", "se_prior", "basis_prior"));
        // Issue #111: the episodic engram; the key is k_00..k_14.
        List<String> engram = new java.util.ArrayList<>(List.of("creature_key", "seq", "time_ms", "episode_id", "drive",
                "close_type", "step_cycle", "steps_to_outcome", "action", "object_type", "h_hunger", "h_sleep", "h_pain",
                "h_tedium", "g_hunger", "g_sleep", "g_pain", "g_tedium", "bootstrap_term"));
        for (int i = 0; i < 15; i++) {
            engram.add(String.format("k_%02d", i));
        }
        columnsByTable.put("episodic_engram", engram);
        // Plan A.3: the per-cycle transition log (only with transitionLoggingEnabled).
        columnsByTable.put("decision_steps", List.of("creature_key", "cycle", "action", "object_type", "target_key",
                "target_sequential", "h_hunger", "h_sleep", "h_pain", "h_tedium", "focal_drive", "target_rank"));
        columnsByTable.put("scene_predictions", List.of("creature_key", "cycle", "model", "action", "target_rank", "p_present", "d_dist", "d_sin", "d_cos",
                "p_contact", "d_hunger", "d_sleep", "d_pain", "d_tedium"));
        columnsByTable.put("planner_values", List.of("creature_key", "cycle", "action", "target_rank", "q", "chosen", "plan_ms", "cached", "reason", "corr", "e_plan", "e_still"));
        columnsByTable.put("cycle_outcomes", List.of("creature_key", "cycle", "d_hunger", "d_sleep", "d_pain", "d_tedium"));
        columnsByTable.put("decision_percepts", List.of("creature_key", "cycle", "rank", "object_key", "object_sequential",
                "object_type", "distance", "angle", "contact", "sense"));
        // Issue #141: the per-query perception log (only with transitionLoggingEnabled).
        columnsByTable.put("perception_queries", List.of("creature_key", "received_at", "query_tick", "decision_cycle", "x", "y",
                "gaze_degrees", "opening", "eye_open", "olfactory_radius", "reported_seen", "reported_smelt",
                "body_in_cone", "body_in_smell_disk"));
        return columnsByTable;
    }

    private static final Map<String, Class<?>> EXPECTED_STATE_CLASS = Map.ofEntries(
            Map.entry("change_stimulus_state", ChangeStimulusState.class),
            Map.entry("stimulus_state", StimulusState.class),
            Map.entry("creature_state", CreatureState.class),
            Map.entry("emotional_state", EmotionalState.class),
            Map.entry("internal_dynamic_state", InternalDynamicState.class),
            Map.entry("eye_state", EyeState.class),
            Map.entry("object_seen_state", ObjectSeenState.class),
            Map.entry("mouth_interactions_state", MouthInteractionState.class),
            Map.entry("nose_state", NoseState.class),
            Map.entry("object_smelt_state", ObjectSmeltState.class),
            Map.entry("chosen_action_state", ChosenActionState.class),
            Map.entry("body_state", BodyState.class),
            Map.entry("behavioural_efficiency_state", BehaviouralEfficiencyState.class),
            Map.entry("regulation_batch_stat", RegulationBatchStat.class),
            Map.entry("engram_state", EngramState.class),
            Map.entry("sleep_episode_state", SleepEpisodeState.class),
            Map.entry("consolidation_episode_stat", ConsolidationEpisodeStat.class),
            Map.entry("consolidation_batch_stat", ConsolidationBatchStat.class),
            Map.entry("memory_trace_stat", MemoryTraceStat.class),
            Map.entry("expectancy_state", ExpectancyState.class),
            Map.entry("neuromodulator_state_log", NeuromodulatorStateLog.class),
            Map.entry("endocrine_state_log", EndocrineStateLog.class),
            Map.entry("action_probability_state", ActionProbabilityState.class),
            Map.entry("memory_decision_state", MemoryDecisionState.class),
            Map.entry("run_info", RunInfoState.class),
            Map.entry("drive_outcome_state", DriveOutcomeState.class),
            Map.entry("episode_return", EpisodeReturnState.class),
            Map.entry("arbitration_decision_state", ArbitrationDecisionState.class),
            Map.entry("operant_update_state", OperantUpdateState.class),
            Map.entry("episodic_engram", EpisodicEngramState.class),
            Map.entry("decision_steps", DecisionStepState.class),
            Map.entry("cycle_outcomes", CycleOutcomeState.class),
            Map.entry("decision_percepts", DecisionPerceptState.class),
            Map.entry("scene_predictions", ScenePredictionState.class),
            Map.entry("planner_values", PlannerValueState.class),
            Map.entry("perception_queries", PerceptionQueryState.class));

    @Test
    void tablesAreThePorted22FollowedByAnyLaterAdditions() {
        List<String> actualOrder = TableSchemas.ALL.stream().map(TableSchemas.TableDef::table).toList();
        assertEquals(EXPECTED_TABLE_ORDER, actualOrder);
        assertEquals(PORTED_TABLE_ORDER, actualOrder.subList(0, PORTED_TABLE_ORDER.size()),
                "the 22 tables ported from ParquetBackend must stay a contiguous, unchanged prefix");
    }

    @Test
    void everyTableHasIdFirstAsAStringColumn() {
        for (TableSchemas.TableDef<?> def : TableSchemas.ALL) {
            TableSchemas.Column<?> first = def.columns().get(0);
            assertEquals("id", first.name(), "table " + def.table() + " must have id first");
            assertEquals(TableSchemas.ColType.STRING, first.type());
        }
    }

    @Test
    void everyTableColumnListMatchesTheOldParquetBackendColumnListExactly() {
        for (TableSchemas.TableDef<?> def : TableSchemas.ALL) {
            List<String> expected = EXPECTED_COLUMNS.get(def.table());
            assertNotNull(expected, "no golden column list for table " + def.table());
            List<String> actual = def.columns().stream().skip(1).map(TableSchemas.Column::name).toList();
            assertEquals(expected, actual, "column mismatch for table " + def.table());
        }
    }

    @Test
    void everyTableIsKeyedByItsExpectedStateClass() {
        for (TableSchemas.TableDef<?> def : TableSchemas.ALL) {
            assertEquals(EXPECTED_STATE_CLASS.get(def.table()), def.stateClass());
        }
    }

    @Test
    void forStateDispatchesEveryConcreteTypeToItsTable() {
        assertEquals("change_stimulus_state", TableSchemas.forState(new ChangeStimulusState()).table());
        assertEquals("stimulus_state", TableSchemas.forState(new StimulusState()).table());
        assertEquals("creature_state", TableSchemas.forState(new CreatureState()).table());
        assertEquals("emotional_state", TableSchemas.forState(new EmotionalState()).table());
        assertEquals("internal_dynamic_state", TableSchemas.forState(new InternalDynamicState()).table());
        assertEquals("eye_state", TableSchemas.forState(new EyeState()).table());
        assertEquals("nose_state", TableSchemas.forState(new NoseState()).table());
        assertEquals("body_state", TableSchemas.forState(new BodyState()).table());
        assertEquals("engram_state", TableSchemas.forState(new EngramState()).table());
        assertEquals("sleep_episode_state", TableSchemas.forState(new SleepEpisodeState()).table());
        assertEquals("memory_trace_stat", TableSchemas.forState(new MemoryTraceStat()).table());
        assertEquals("consolidation_batch_stat", TableSchemas.forState(new ConsolidationBatchStat()).table());
        assertEquals("neuromodulator_state_log", TableSchemas.forState(new NeuromodulatorStateLog()).table());
        assertEquals("endocrine_state_log", TableSchemas.forState(new EndocrineStateLog()).table());
    }

    @Test
    void forStateResolvesTheArbitrationDecisionState() {
        assertEquals("arbitration_decision_state", TableSchemas.forState(new ArbitrationDecisionState()).table());
    }

    @Test
    void everyArbitrationGetterIsTotalOnADefaultConstructedRow() {
        // NaN-backed doubles and the enum-keyed arrays must read as null in the table, never throw.
        TableSchemas.TableDef<ArbitrationDecisionState> def = (TableSchemas.TableDef<ArbitrationDecisionState>)
                TableSchemas.forState(new ArbitrationDecisionState());
        ArbitrationDecisionState blank = new ArbitrationDecisionState();
        for (TableSchemas.Column<ArbitrationDecisionState> c : def.columns()) {
            c.getter().apply(blank);
        }
        assertNull(getterValue("arbitration_decision_state", "runnerup_q", blank));
        assertNull(getterValue("arbitration_decision_state", "operant_conf", blank));
    }

    @Test
    void forStateThrowsOnAnUnknownPersistenceStateType() {
        PersistenceState unknown = new PersistenceState() {
        };
        assertThrows(IllegalArgumentException.class, () -> TableSchemas.forState(unknown));
    }

    // --- getter fidelity spot checks (null-safety, enum-to-name, SequentialId expansion) -----

    @SuppressWarnings("unchecked")
    private static Object getterValue(String table, String column, PersistenceState state) {
        TableSchemas.TableDef<PersistenceState> def =
                (TableSchemas.TableDef<PersistenceState>) TableSchemas.forState(state);
        for (TableSchemas.Column<PersistenceState> c : def.columns()) {
            if (c.name().equals(column)) return c.getter().apply(state);
        }
        throw new AssertionError("no such column: " + table + "." + column);
    }

    @Test
    void sequentialIdExpandsToTwoColumnsOrBothNullWhenAbsent() {
        ChangeStimulusState withId = new ChangeStimulusState(null, null, "cls", new SequentialId(7).next(), 42L);
        assertEquals(7L, getterValue("change_stimulus_state", "key", withId));
        assertEquals(1L, getterValue("change_stimulus_state", "sequential", withId));

        ChangeStimulusState withoutId = new ChangeStimulusState();
        assertNull(getterValue("change_stimulus_state", "key", withoutId));
        assertNull(getterValue("change_stimulus_state", "sequential", withoutId));
    }

    @Test
    void enumGetterReturnsNameOrNull() {
        ObjectSeenState withType = new ObjectSeenState();
        withType.setType(FruitType.RED_APPLE);
        assertEquals("RED_APPLE", getterValue("object_seen_state", "type", withType));

        ObjectSeenState withoutType = new ObjectSeenState();
        assertNull(getterValue("object_seen_state", "type", withoutType));
    }

    @Test
    void uuidReferenceGetterReturnsStringOrNullWhenTheReferencedObjectIsAbsent() {
        EyeState withRef = new EyeState();
        ChangeStimulusState ref = new ChangeStimulusState();
        withRef.setChangeStimulusState(ref);
        assertEquals(ref.getId().toString(), getterValue("eye_state", "changestimulusstate_id", withRef));

        EyeState withoutRef = new EyeState();
        assertNull(getterValue("eye_state", "changestimulusstate_id", withoutRef));
    }

    @Test
    void primitiveNumericAndBooleanFieldsAreNeverNull() {
        CreatureState cs = new CreatureState(new SequentialId(3), true);
        assertEquals(0L, getterValue("creature_state", "borntime", cs));
        assertEquals(true, getterValue("creature_state", "gender", cs));
    }

    @Test
    void floatLossFieldIsWidenedToDouble() {
        ConsolidationBatchStat cb = new ConsolidationBatchStat(1, 2, 3, 4, 0.5f);
        Object loss = getterValue("consolidation_batch_stat", "loss", cb);
        assertInstanceOf(Double.class, loss);
        assertEquals(0.5, (double) loss, 1e-9);
    }
}
