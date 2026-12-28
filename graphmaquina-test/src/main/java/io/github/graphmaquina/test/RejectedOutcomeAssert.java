package io.github.graphmaquina.test;

import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.RejectionDetail;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.test.internal.Checks;
import java.util.Optional;
import lombok.NonNull;

/**
 * Chainable, typed assertion over an {@link Outcome.Rejected}, obtained from {@link
 * OutcomeAssert#isRejected()}. No action ran and nothing was committed, so the entity stays where it was
 * and there is no destination to read: the same identifier may reach different states from different
 * origins. The rejections the engine produces are told apart by their {@link RejectionKind} — no edge
 * leaves the origin under that identifier, a guard said no and named itself, the entity is a sub-machine whose
 * parent does not hold it, or the identifier is an exit of the sub-machine bound to the origin.
 *
 * @param <E> entity type of the machine
 * @param <S> state enum of the machine
 * @param <T> transition identifier enum of the machine
 */
public final class RejectedOutcomeAssert<E, S extends Enum<S>, T extends Enum<T>>
        extends BaseOutcomeAssert<E, S, T, RejectedOutcomeAssert<E, S, T>> {

    private final Outcome.Rejected<E, S, T> rejected;

    RejectedOutcomeAssert(ViewContext context, Outcome.Rejected<E, S, T> rejected) {
        super(context, rejected);
        this.rejected = rejected;
    }

    @Override
    protected RejectedOutcomeAssert<E, S, T> self() {
        return this;
    }

    /** No edge is keyed by the origin and the requested identifier, so no guard was ever reached. */
    public RejectedOutcomeAssert<E, S, T> hasNoTransition() {
        Checks.equal(context, FixedProperty.KIND, RejectionKind.NO_TRANSITION, rejected.kind());
        return this;
    }

    /** The edge existed and a guard rejected it, which is what carries a guard name. */
    public RejectedOutcomeAssert<E, S, T> isRejectedByGuardNamed(@NonNull GuardName expected) {
        Checks.equal(context, FixedProperty.KIND, RejectionKind.GUARD, rejected.kind());
        Checks.equal(context, FixedProperty.GUARD, Optional.of(expected), rejected.guard());
        return this;
    }

    /**
     * The entity is a sub-machine whose parent does not hold it, so the request was refused before any edge was
     * resolved.
     */
    public RejectedOutcomeAssert<E, S, T> isDetached() {
        Checks.equal(context, FixedProperty.KIND, RejectionKind.DETACHED, rejected.kind());
        return this;
    }

    /** The identifier is an exit of the sub-machine bound to the origin, which only the end of that child runs. */
    public RejectedOutcomeAssert<E, S, T> isReservedExit() {
        Checks.equal(context, FixedProperty.KIND, RejectionKind.RESERVED_EXIT, rejected.kind());
        return this;
    }

    /**
     * The constant the rejection gives: the guard's, or the one the policy of the origin declares. A reason the library
     * words itself is no constant, and {@link #hasExplanation(String)} reads its text.
     */
    public RejectedOutcomeAssert<E, S, T> hasReason(@NonNull RejectionReason expectedReason) {
        Checks.equal(context, FixedProperty.REASON, expectedReason, rejected.reason());
        return this;
    }

    /** The detail the guard gave with its reason, compared by value; a rejection without one fails. */
    public RejectedOutcomeAssert<E, S, T> hasDetail(@NonNull RejectionDetail<?> expected) {
        Checks.equal(context, FixedProperty.DETAIL, Optional.of(expected), rejected.detail());
        return this;
    }
}
