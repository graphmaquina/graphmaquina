package io.github.graphmaquina.test.probe;

import io.github.graphmaquina.test.FixedProperty;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.ViewContext;
import io.github.graphmaquina.test.internal.Waits;
import java.time.Duration;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/** The failures of a controlled fixture with no invocation to hand out, which the action's and the guard's share. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class InvocationFailures {

    /** The fixture, as its failures name it. */
    @NonNull
    private final ViewContext context;

    /** The fixture is closed, so nothing can arrive any more. */
    GraphAssertionError closed() {
        return new GraphAssertionError(context, FixedProperty.INVOCATION, "an open fixture", "closed");
    }

    /** The budget of the wait expired. */
    GraphAssertionError expired(Duration budget) {
        return new GraphAssertionError(
                context, FixedProperty.INVOCATION, Waits.describeBudget(budget), "no invocation arrived");
    }

    /** The thread that waited was interrupted. */
    GraphAssertionError interrupted() {
        return new GraphAssertionError(context, FixedProperty.INVOCATION, "an invocation", Waits.INTERRUPTED_TEXT);
    }
}
