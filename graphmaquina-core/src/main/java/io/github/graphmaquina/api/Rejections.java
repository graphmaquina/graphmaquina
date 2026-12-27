package io.github.graphmaquina.api;

import io.github.graphmaquina.internal.Messages;
import io.github.graphmaquina.name.GuardName;
import java.util.Optional;

/** What a rejection must hold, whether a call or an eligibility check reports it. */
final class Rejections {

    private Rejections() { }

    /**
     * Refuses a blank reason, a guard on a rejection of another kind than {@link RejectionKind#GUARD}, and a rejection
     * of that kind without its guard, in this order.
     *
     * @throws IllegalArgumentException saying which
     */
    static void check(String reason, RejectionKind kind, Optional<GuardName> guard) {
        if (reason.isBlank()) {
            throw new IllegalArgumentException(Messages.BLANK_REASON_MESSAGE);
        }
        if (kind != RejectionKind.GUARD && guard.isPresent()) {
            throw new IllegalArgumentException("a " + kind + " rejection carries no guard");
        }
        if (kind == RejectionKind.GUARD && guard.isEmpty()) {
            throw new IllegalArgumentException("a " + RejectionKind.GUARD
                    + " rejection names the guard that rejected");
        }
    }
}
