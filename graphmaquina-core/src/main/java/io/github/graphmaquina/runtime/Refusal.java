package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.RejectionDetail;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.internal.EngineReason;
import io.github.graphmaquina.internal.Reasons;
import io.github.graphmaquina.name.GuardName;
import java.util.Optional;

/**
 * Why a step refuses its request: one value from where the engine finds the refusal to the outcome, the check or the
 * trail that reports it, so that what a guard gave with its reason travels with it. The other kinds have no detail.
 */
record Refusal(RejectionReason reason, Optional<RejectionDetail<?>> detail, RejectionKind kind,
               Optional<GuardName> guard) {

    /** No edge that the request may take leaves the state; {@code reason} is the one the state's policy gives. */
    static Refusal noTransition(RejectionReason reason) {
        return new Refusal(reason, Optional.empty(), RejectionKind.NO_TRANSITION, Optional.empty());
    }

    static Refusal byGuard(GuardName guard, GuardResult.Reject verdict) {
        return new Refusal(verdict.reason(), verdict.detail(), RejectionKind.GUARD, Optional.of(guard));
    }

    static Refusal detached(EngineReason reason) {
        return new Refusal(reason, Optional.empty(), RejectionKind.DETACHED, Optional.empty());
    }

    static Refusal reservedExit(EngineReason reason) {
        return new Refusal(reason, Optional.empty(), RejectionKind.RESERVED_EXIT, Optional.empty());
    }

    /** The refusal in words, printed as {@link Reasons#text} does. */
    String text() {
        return Reasons.text(reason, detail);
    }

    /** What refused, as the abort of a nested rejection names it. */
    String describeSource() {
        // Not a switch, as in Transaction.statesWritten.
        if (kind == RejectionKind.NO_TRANSITION) {
            return "no such transition";
        }
        if (kind == RejectionKind.GUARD) {
            return CallLog.showGuard(guard.orElseThrow());
        }
        return kind == RejectionKind.DETACHED ? "detached sub-machine" : "reserved exit";
    }
}
