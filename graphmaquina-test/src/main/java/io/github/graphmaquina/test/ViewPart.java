package io.github.graphmaquina.test;

import lombok.RequiredArgsConstructor;

/** What a view opens another view on, by the name of the accessor that opens it. */
@RequiredArgsConstructor
enum ViewPart {

    RECORDS("records"),
    STARTS("starts"),
    FLOW("flow"),
    TRAIL("trail"),
    HOPS("hops"),
    JOURNAL("journal"),
    OUTCOME("outcome"),
    REACTIONS("reactions"),
    AUTOMATIC_STEPS("automaticSteps"),
    AUTOMATIC_FAILURE("automaticFailure"),
    AUTOMATIC_ABORT("automaticAbort"),
    AUTOMATIC_BLOCK("automaticBlock"),
    REJECTED("rejected"),
    REJECTIONS("rejections");

    private final String label;

    @Override
    public String toString() {
        return label;
    }
}
