package io.github.graphmaquina.test.internal;

import io.github.graphmaquina.test.ViewContext;
import lombok.Getter;

/**
 * The views that no other view opened, each over a subject or an operation the test handed in: what the failures of
 * such a view name it by. The label is the constant's name in words, but for the one written out.
 */
@Getter
public enum RootView {
    ABORT,
    ACTION_CALL,
    ACTION_OUTCOME,
    AFTER_COMMIT_FAILURE("after-commit failure"),
    ASYNC_TEST,
    AUTOMATIC_STEPS,
    CALL_FAILURE,
    CALL_TRACE,
    CASCADE_ABORT,
    CHOICE_ELIGIBILITY,
    COMMIT_FAILURE,
    CONTROLLED_ASYNC_ACTION,
    CONTROLLED_ASYNC_GUARD,
    ELIGIBILITY,
    ENTITY,
    FAILURE,
    FLOW,
    GRAPH,
    GUARD_CALL,
    GUARD_RESULT,
    INVALID_GRAPH,
    JOURNAL,
    OPERATION,
    OUTCOME,
    REACTIONS,
    RECORDED_TRANSITIONS,
    STARTS,
    STATE_SNAPSHOT,
    STATE_WRITES,
    TRAIL,
    TRANSITION_RECORDS;

    private final ViewContext context;

    RootView() {
        context = new ViewContext(LabelStyle.WORDS.label(this));
    }

    RootView(String label) {
        context = new ViewContext(label);
    }
}
