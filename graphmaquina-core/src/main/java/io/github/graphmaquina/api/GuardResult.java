package io.github.graphmaquina.api;

import io.github.graphmaquina.internal.Messages;
import lombok.NonNull;

/**
 * Result of running a {@link TransitionGuard} or {@link AsyncTransitionGuard}: either {@link Pass} or {@link Reject}.
 */
public sealed interface GuardResult permits GuardResult.Pass, GuardResult.Reject {

    /** A guard that allows the transition to proceed. */
    record Pass() implements GuardResult { }

    /** A guard that blocks the transition, carrying the reason it was rejected, which must not be blank. */
    record Reject(@NonNull String reason) implements GuardResult {
        public Reject {
            if (reason.isBlank()) {
                throw new IllegalArgumentException(Messages.BLANK_REASON_MESSAGE);
            }
        }
    }

    static GuardResult pass() {
        return new Pass();
    }

    static GuardResult reject(String reason) {
        return new Reject(reason);
    }
}
