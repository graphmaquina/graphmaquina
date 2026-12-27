package io.github.graphmaquina.api;

import io.github.graphmaquina.name.GuardName;
import java.util.Optional;

/** What a rejection must hold, whether a call or an eligibility check reports it. */
final class Rejections {

    private Rejections() { }

    /**
     * Refuses a guard, and then a detail, on a rejection of another kind than {@link RejectionKind#GUARD}, and a
     * rejection of that kind without its guard, in this order.
     *
     * @throws IllegalArgumentException saying which
     */
    static void check(Optional<RejectionDetail<?>> detail, RejectionKind kind, Optional<GuardName> guard) {
        if (kind != RejectionKind.GUARD && guard.isPresent()) {
            throw new IllegalArgumentException("a " + kind + " rejection carries no guard");
        }
        if (kind != RejectionKind.GUARD && detail.isPresent()) {
            throw new IllegalArgumentException("a " + kind + " rejection carries no detail");
        }
        if (kind == RejectionKind.GUARD && guard.isEmpty()) {
            throw new IllegalArgumentException("a " + RejectionKind.GUARD
                    + " rejection names the guard that rejected");
        }
    }

    static <R extends Enum<R> & RejectionReason> Optional<R> reason(RejectionReason reason, Class<R> type) {
        return Optional.of(reason).filter(type::isInstance).map(type::cast);
    }

    static <D extends RejectionDetail<?>> Optional<D> detail(Optional<RejectionDetail<?>> detail, Class<D> type) {
        return detail.filter(type::isInstance).map(type::cast);
    }
}
