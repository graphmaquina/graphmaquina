package io.github.graphmaquina.test.snapshot;

import lombok.RequiredArgsConstructor;

/** The fixed segments of a snapshot path, which the names of states and identifiers and the indexes go between. */
@RequiredArgsConstructor
enum Segment {

    MACHINE("machine"),
    ENTITY("entity"),
    STATES("states"),
    TRANSITIONS("transitions"),
    INITIAL("initial"),
    HAS_ASYNC("hasAsync"),
    AUTOMATIC_CHAIN("automaticChain"),
    CATALOG("catalog"),
    COUNT("count"),
    TERMINALS("terminals"),
    TO("to"),
    KIND("kind"),
    ON_FAILURE("onFailure"),
    ON_FAILURE_CONTINUES("onFailureContinues"),
    ACTION("action"),
    NAME("name"),
    ASYNC("async"),
    GUARDS("guards"),
    FAILS_ON("failsOn"),
    TIMEOUT("timeout"),
    AFTER_COMMIT("afterCommit"),
    AUTOMATIC("automatic"),
    GATE("gate"),
    EXTERNAL("external"),
    AUTOMATIC_ORDER("automaticOrder"),
    RECOVERIES("recoveries"),
    TRANSITION("transition"),
    CONTINUES("continues"),
    POLICIES("policies"),
    OTHERWISE("otherwise"),
    REJECTS("rejects"),
    SUBMACHINES("submachines"),
    CHILD("child"),
    EXITS("exits"),
    WATCHES("watches"),
    PEER("peer"),
    RULES("rules"),
    CONDITION("condition");

    private final String label;

    @Override
    public String toString() {
        return label;
    }
}
