package io.github.graphmaquina.test;

import io.github.graphmaquina.test.internal.Checks;
import io.github.graphmaquina.test.internal.Wording.Wanted;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * Expectations every failure view shares, returning the concrete view so that a chain keeps the narrowed
 * type. They read {@link Throwable#getCause()} and nothing else: a message is engine wording, so no
 * expectation here parses one.
 *
 * @param <SELF> the concrete view returned by every expectation
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public abstract class BaseFailureAssert<SELF extends BaseFailureAssert<SELF>> {

    /** Prefix of every failure message raised by this view. */
    final ViewContext context;

    /** The throwable under test, null only for a view built straight from a null subject. */
    final Throwable actual;

    /** The concrete view, so that an inherited expectation returns the narrowed type. */
    protected abstract SELF self();

    /** Satisfied by any cause the type accepts, subclasses included; a failure without a cause never does. */
    public SELF hasCause(@NonNull Class<? extends Throwable> expected) {
        Throwable failure = Checks.subject(context, FixedProperty.CAUSE, expected, actual);
        Throwable cause = failure.getCause();
        if (!expected.isInstance(cause)) {
            Checks.fail(context, FixedProperty.CAUSE, expected, cause);
        }
        return self();
    }

    /** Compares by reference, so a distinct throwable that compares equal does not satisfy it. */
    public SELF hasCauseSameAs(@NonNull Throwable expected) {
        Throwable failure = Checks.subject(context, FixedProperty.CAUSE, expected, actual);
        Checks.same(context, FixedProperty.CAUSE, expected, failure.getCause());
        return self();
    }

    public SELF hasNoCause() {
        Throwable failure = Checks.subject(context, FixedProperty.CAUSE, Wanted.NO_CAUSE, actual);
        Throwable cause = failure.getCause();
        if (cause != null) {
            Checks.fail(context, FixedProperty.CAUSE, Wanted.NO_CAUSE, cause);
        }
        return self();
    }
}
