package io.github.graphmaquina.test.probe;

import io.github.graphmaquina.test.FixedProperty;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.ViewContext;
import io.github.graphmaquina.test.internal.Checks;
import io.github.graphmaquina.test.internal.Waits;
import io.github.graphmaquina.test.internal.Wording.Found;
import io.github.graphmaquina.test.internal.Wording.Wanted;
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
        return Checks.unmet(context, FixedProperty.INVOCATION, Wanted.AN_OPEN_FIXTURE, Found.CLOSED);
    }

    /** The budget of the wait expired. */
    GraphAssertionError expired(Duration budget) {
        return Checks.mismatch(
                context, FixedProperty.INVOCATION, Waits.describeBudget(budget), Found.NO_INVOCATION_ARRIVED);
    }

    /** The thread that waited was interrupted. */
    GraphAssertionError interrupted() {
        return Checks.unmet(
                context, FixedProperty.INVOCATION, Wanted.AN_INVOCATION, Found.TEST_THREAD_INTERRUPTED);
    }
}
