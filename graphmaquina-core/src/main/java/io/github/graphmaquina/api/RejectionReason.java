package io.github.graphmaquina.api;

/**
 * Why a machine refuses a request. An application gives the constants of an enum that implements this interface; the
 * library gives a reason of its own for what it refuses by itself, such as a request from a terminal state without a
 * policy. The caller decides on the constant, and a person reads {@link #text()}.
 */
public interface RejectionReason {

    /**
     * The reason in words, which the logs, the messages and {@link Outcome#explanation()} print unless the guard gave a
     * detail: the constant's name, unless the enum words it. An enum that does must answer the same text each time,
     * never null nor blank, and must not throw.
     */
    default String text() {
        return ((Enum<?>) this).name();
    }
}
