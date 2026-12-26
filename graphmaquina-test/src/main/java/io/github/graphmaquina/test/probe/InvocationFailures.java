package io.github.graphmaquina.test.probe;

import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.internal.Waits;
import java.time.Duration;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/** The failures of a controlled fixture that has no invocation to hand out, which the action's and the guard's share. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class InvocationFailures {

    private static final String INVOCATION_LABEL = "invocation";

    /** The fixture, as its failures name it. */
    @NonNull
    private final String contextLabel;

    /** The fixture is closed, so nothing can arrive any more. */
    GraphAssertionError closed() {
        return new GraphAssertionError(contextLabel, INVOCATION_LABEL, "an open fixture", "closed");
    }

    /** The budget of the wait expired. */
    GraphAssertionError expired(Duration budget) {
        return new GraphAssertionError(
                contextLabel, INVOCATION_LABEL, Waits.describeBudget(budget), "no invocation arrived");
    }

    /** The thread that waited was interrupted. */
    GraphAssertionError interrupted() {
        return new GraphAssertionError(contextLabel, INVOCATION_LABEL, "an invocation", Waits.INTERRUPTED_TEXT);
    }
}
