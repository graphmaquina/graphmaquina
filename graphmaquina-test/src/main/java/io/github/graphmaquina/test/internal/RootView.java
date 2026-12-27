package io.github.graphmaquina.test.internal;

import io.github.graphmaquina.test.ViewContext;
import lombok.Getter;

/**
 * The views that no other view opened, each over a subject or an operation the test handed in: what the failures of
 * such a view name it by. The label is the constant's name in words, but for the one written out. One that another
 * view can open too, such as the trail of a flow, is a {@code ViewPart} and is not repeated here.
 */
@Getter
public enum RootView {
    ABORT,
    ACTION_CALL,
    ACTION_OUTCOME,
    AFTER_COMMIT_FAILURE("after-commit failure"),
    ASYNC_TEST,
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
    GRAPH,
    GUARD_CALL,
    GUARD_RESULT,
    INVALID_GRAPH,
    OPERATION,
    RECORDED_TRANSITIONS,
    STATE_SNAPSHOT,
    STATE_WRITES,
    TRANSITION_RECORDS;

    private final ViewContext context;

    RootView() {
        context = new ViewContext(LabelStyle.WORDS.label(this));
    }

    RootView(String label) {
        context = new ViewContext(label);
    }
}
