package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.Outcome;

/** How the tests of this package name what a call threw, or what it returned instead. */
final class ThrownNames {

    /** What stands between what a call threw and its cause. */
    static final String CAUSED_BY = " caused by ";

    /** What stands before the cause of an abort. */
    static final String ABORTED_BY = "aborted by ";

    /** What stands for the exception that poisoned the call, thrown again. */
    static final String THE_POISON = "the poison";

    private ThrownNames() { }

    /** {@code returned <code>}, where {@code outcome} is what the call returned. */
    static String returned(Outcome<?, ?, ?> outcome) {
        return "returned " + outcome.code();
    }

    /** The simple name of {@code thrown}, followed by {@code caused by <simple name>} when it has a cause. */
    static String withCause(Throwable thrown) {
        return thrown.getClass().getSimpleName()
                + (thrown.getCause() == null ? "" : causedBy(thrown.getCause()));
    }

    /** {@code caused by <simple name>}, with a space before it. */
    static String causedBy(Throwable cause) {
        return CAUSED_BY + cause.getClass().getSimpleName();
    }
}
