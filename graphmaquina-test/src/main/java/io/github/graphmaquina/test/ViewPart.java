package io.github.graphmaquina.test;

import io.github.graphmaquina.test.internal.LabelStyle;

/** What a view opens another view on, by the name of the accessor that opens it: the constant's in camel case. */
enum ViewPart {

    RECORDS,
    STARTS,
    FLOW,
    TRAIL,
    HOPS,
    JOURNAL,
    OUTCOME,
    REACTIONS,
    AUTOMATIC_STEPS,
    AUTOMATIC_FAILURE,
    AUTOMATIC_ABORT,
    AUTOMATIC_BLOCK,
    REJECTED,
    REJECTIONS;

    private final String label = LabelStyle.LOWER_CAMEL.label(this);

    @Override
    public String toString() {
        return label;
    }
}
