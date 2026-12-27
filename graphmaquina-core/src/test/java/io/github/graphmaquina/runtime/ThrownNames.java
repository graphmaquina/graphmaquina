package io.github.graphmaquina.runtime;

/** How the tests of this package name what a call threw. */
final class ThrownNames {

    /** What stands between what a call threw and its cause. */
    static final String CAUSED_BY = " caused by ";

    /** What stands before the cause of an abort. */
    static final String ABORTED_BY = "aborted by ";

    private ThrownNames() { }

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
