package io.github.graphmaquina.api;

import io.github.graphmaquina.internal.EngineReason;
import io.github.graphmaquina.internal.Reasons;
import java.util.Optional;
import lombok.NonNull;

/**
 * Result of running a {@link TransitionGuard} or {@link AsyncTransitionGuard}: either {@link Pass} or {@link Reject}.
 */
public sealed interface GuardResult permits GuardResult.Pass, GuardResult.Reject {

    /** A guard that allows the transition to proceed. */
    record Pass() implements GuardResult { }

    /**
     * A guard that blocks the transition: the reason it gives, and the detail it gave with it, if any. The constructor
     * refuses a detail whose {@code reason()} is null with {@link NullPointerException}, and with
     * {@link IllegalArgumentException} a reason that is neither an enum constant nor one of the library's own, a detail
     * that names another reason, and a null or blank text, of the reason or of the detail. What {@code text()} throws
     * propagates.
     */
    record Reject(@NonNull RejectionReason reason, @NonNull Optional<RejectionDetail<?>> detail)
            implements GuardResult {
        public Reject {
            Reasons.requireGiven(reason, detail);
        }
    }

    static GuardResult pass() {
        return new Pass();
    }

    /** Refuses for {@code reason}, a constant of the application's enum. */
    static <R extends Enum<R> & RejectionReason> GuardResult reject(R reason) {
        return new Reject(reason, Optional.empty());
    }

    /** Refuses for the reason {@code detail} names, and hands the detail to whoever reads the refusal. */
    static <R extends Enum<R> & RejectionReason> GuardResult reject(@NonNull RejectionDetail<R> detail) {
        return new Reject(detail.reason(), Optional.of(detail));
    }

    /** Refuses with a text that is no constant of an enum, so {@code reason(Class)} finds none in the refusal. */
    static GuardResult reject(@NonNull String reason) {
        return new Reject(EngineReason.of(reason), Optional.empty());
    }
}
