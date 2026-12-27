package io.github.graphmaquina.runtime;

/** How the tests of this package name what a call threw. */
final class ThrownNames {

    private ThrownNames() { }

    /** The simple name of {@code thrown}, followed by {@code caused by <simple name>} when it has a cause. */
    static String withCause(Throwable thrown) {
        return thrown.getClass().getSimpleName()
                + (thrown.getCause() == null ? "" : " caused by " + thrown.getCause().getClass().getSimpleName());
    }
}
