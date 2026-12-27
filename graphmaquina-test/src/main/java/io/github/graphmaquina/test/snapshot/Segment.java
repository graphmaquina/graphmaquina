package io.github.graphmaquina.test.snapshot;

import io.github.graphmaquina.test.internal.LabelStyle;

/**
 * The fixed segments of a snapshot path, which the names of states and identifiers and the indexes go between. Each is
 * written as its constant's name in camel case.
 */
enum Segment {

    MACHINE,
    ENTITY,
    STATES,
    TRANSITIONS,
    INITIAL,
    HAS_ASYNC,
    AUTOMATIC_CHAIN,
    CATALOG,
    COUNT,
    TERMINALS,
    TO,
    KIND,
    ON_FAILURE,
    ON_FAILURE_CONTINUES,
    ACTION,
    NAME,
    ASYNC,
    GUARDS,
    FAILS_ON,
    TIMEOUT,
    AFTER_COMMIT,
    AUTOMATIC,
    GATE,
    EXTERNAL,
    AUTOMATIC_ORDER,
    RECOVERIES,
    TRANSITION,
    CONTINUES,
    POLICIES,
    OTHERWISE,
    REJECTS,
    SUBMACHINES,
    CHILD,
    EXITS,
    WATCHES,
    PEER,
    RULES,
    CONDITION;

    private final String label = LabelStyle.LOWER_CAMEL.label(this);

    @Override
    public String toString() {
        return label;
    }
}
