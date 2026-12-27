package io.github.graphmaquina.internal;

import lombok.RequiredArgsConstructor;

/** The list parameters of the API that refuse a null element, each under its name. Not part of the API. */
@RequiredArgsConstructor
public enum ListArgument {
    /** The identifiers a choice tries in order. */
    CANDIDATES("candidates"),
    /** The throwable types that select the recovery of a kind. */
    FAILS_ON("failsOn"),
    /** The peers a cascade moves. */
    PEERS("peers"),
    /** The throwable types a guard lets out. */
    PROPAGATES("propagates"),
    /** The order of the automatic edges of a state. */
    TRANSITIONS("transitions");

    private final String label;

    /** Refuses a null element of this list. */
    public String describeNullElement() {
        return label + " contains a null element";
    }
}
