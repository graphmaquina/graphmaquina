package io.github.graphmaquina.test;

import io.github.graphmaquina.test.internal.LabelStyle;

/**
 * The properties that the assertions of this module check under a label that never varies. The few that name a
 * position, a key or a type as well are the records of {@link CheckedProperty}. The label is the constant's name in
 * words, or in camel case for the two that are named like the member of the definition they check.
 */
public enum FixedProperty implements CheckedProperty {

    ABORTED_AUTOMATIC_STEP,
    ABORTED_REACTION,
    ACTION,
    ACTIONS,
    APPLIED,
    APPLIED_SIZE,
    ASYNC,
    ASYNC_ACTION,
    AT,
    AUTOMATIC,
    AUTOMATIC_ABORT,
    AUTOMATIC_BLOCK,
    AUTOMATIC_FAILURE,
    AUTOMATIC_TRANSITIONS,
    AUTOMATIC_CHAIN(LabelStyle.LOWER_CAMEL),
    CALL,
    CASCADE_PATH,
    CAUSE,
    CHANGES,
    CHILD,
    CHILD_STARTS,
    CHOSEN,
    CODE,
    CODES,
    COMPLETION,
    CONTENT,
    COUNT,
    CYCLES,
    DEFAULT_REASON,
    DEPTH,
    ENTITY,
    ENTITY_AUTOMATIC_STEPS,
    ENTITY_REACTIONS,
    ENTITY_RECORDS,
    ENTITY_STATE,
    ENTRY,
    ENTRY_TYPES,
    ERROR_COUNT,
    EXITS,
    EXPLANATION,
    EXTERNAL,
    FAILED_ENTITY,
    FAILS_ON(LabelStyle.LOWER_CAMEL),
    FAILURE,
    FAILURE_KIND,
    FAILURE_ROUTE_CONTINUES,
    FAILURE_TRANSITION,
    FROM,
    GATE,
    GUARD,
    GUARDS,
    HOOK,
    HOPS,
    INITIAL,
    INPUT,
    INPUT_IDENTITY,
    INPUT_TYPE,
    INVOCATION,
    KEY,
    KEYS,
    KIND,
    LAST_ENTRY,
    MOVED_TO,
    NAMES,
    NODE,
    NODES,
    OUTCOME,
    PARENT,
    PARENT_KEY,
    PATH,
    PEER,
    PENDING,
    PENDING_SIZE,
    PHASE,
    PREVIOUS,
    PROBLEM_COUNT,
    REACHABLE,
    REASON,
    RECORDED_STATE,
    RECOVERY_CONTINUES,
    RECOVERY_RULE,
    RECOVERY_RULES,
    REJECTIONS,
    REQUESTED_TRANSITION,
    RULES,
    SHORTEST_PATH,
    SIZE,
    STATE,
    STATES_WRITTEN,
    STATUS,
    STATUSES,
    SUBMACHINE,
    SUCCESSORS,
    SYNC_ACTION,
    TARGET,
    TERMINALS,
    TIMEOUT,
    TO,
    TRANSITION,
    TRANSITIONS,
    TYPE,
    VARIANT,
    WATCH;

    private final String label;

    FixedProperty() {
        this(LabelStyle.WORDS);
    }

    FixedProperty(LabelStyle style) {
        label = style.label(this);
    }

    @Override
    public String label() {
        return label;
    }

    @Override
    public String toString() {
        return label;
    }
}
