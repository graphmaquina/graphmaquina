package io.github.graphmaquina.test;

import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.api.RejectionDetail;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.test.internal.Checks;
import io.github.graphmaquina.test.internal.RootView;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * Chainable, typed assertion over an {@link Eligibility}, the answer of an eligibility check. Nothing ran and
 * nothing was committed, and neither variant reports a destination, so there is none to read. One view serves
 * both variants and every expectation returns it, so a chain keeps its types.
 *
 * <p>{@link #isEligible()} and {@link #isIneligible()} assert the variant. The expectations about a refusal, which
 * are the kind ({@link #hasNoTransition()}, {@link #isRejectedByGuardNamed(GuardName)}, {@link #isDetached()},
 * {@link #isReservedExit()}), {@link #hasReason(RejectionReason)}, {@link #hasDetail(RejectionDetail)} and
 * {@link #hasExplanation(String)}, need an ineligible answer: on an eligible one they fail as an assertion on the
 * variant, never with a cast. {@link #from(Enum)} and {@link #transition(Enum)} read what both variants report.
 *
 * <p>A failure names the view {@code eligibility}. A null subject reaches the view untouched and fails, inspectably,
 * on the first expectation called on it.
 *
 * @param <E> entity type of the machine
 * @param <S> state enum of the machine
 * @param <T> transition identifier enum of the machine
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class EligibilityAssert<E, S extends Enum<S>, T extends Enum<T>> {

    private static final ViewContext CONTEXT = RootView.ELIGIBILITY.context();

    private final Eligibility<E, S, T> actual;

    /** The view over {@code actual}, which may be null and then fails on the first expectation called on it. */
    public static <E, S extends Enum<S>, T extends Enum<T>> EligibilityAssert<E, S, T> assertThat(
            Eligibility<E, S, T> actual) {
        return new EligibilityAssert<>(actual);
    }

    /** The check found nothing that refuses the request from the state it read. */
    public EligibilityAssert<E, S, T> isEligible() {
        Checks.narrow(CONTEXT, FixedProperty.VARIANT, Eligibility.Eligible.class, actual);
        return this;
    }

    /** The check found a refusal, whose kind, guard, reason and detail the other expectations then read. */
    public EligibilityAssert<E, S, T> isIneligible() {
        ineligible();
        return this;
    }

    /** No edge is keyed by the state the check read and the identifier it asked about, so no guard was reached. */
    public EligibilityAssert<E, S, T> hasNoTransition() {
        Checks.equal(CONTEXT, FixedProperty.KIND, RejectionKind.NO_TRANSITION, ineligible().kind());
        return this;
    }

    /** The edge exists and a guard refuses it, which is what carries a guard name. */
    public EligibilityAssert<E, S, T> isRejectedByGuardNamed(@NonNull GuardName expected) {
        Eligibility.Ineligible<E, S, T> answer = ineligible();
        Checks.equal(CONTEXT, FixedProperty.KIND, RejectionKind.GUARD, answer.kind());
        Checks.equal(CONTEXT, FixedProperty.GUARD, Optional.of(expected), answer.guard());
        return this;
    }

    /** The entity is a sub-machine whose parent does not hold it, so the check stopped before any edge was resolved. */
    public EligibilityAssert<E, S, T> isDetached() {
        Checks.equal(CONTEXT, FixedProperty.KIND, RejectionKind.DETACHED, ineligible().kind());
        return this;
    }

    /** The identifier is an exit of the sub-machine bound to the state the check read, which only its end runs. */
    public EligibilityAssert<E, S, T> isReservedExit() {
        Checks.equal(CONTEXT, FixedProperty.KIND, RejectionKind.RESERVED_EXIT, ineligible().kind());
        return this;
    }

    /**
     * The constant the refusal gives: the guard's, or the one the policy of the state declares. A reason the library
     * words itself is no constant, and {@link #hasExplanation(String)} reads its text.
     */
    public EligibilityAssert<E, S, T> hasReason(@NonNull RejectionReason expectedReason) {
        Checks.equal(CONTEXT, FixedProperty.REASON, expectedReason, ineligible().reason());
        return this;
    }

    /** The detail the guard gave with its reason, compared by value; a refusal without one fails. */
    public EligibilityAssert<E, S, T> hasDetail(@NonNull RejectionDetail<?> expected) {
        Checks.equal(CONTEXT, FixedProperty.DETAIL, Optional.of(expected), ineligible().detail());
        return this;
    }

    /** The words of the refusal: the text of its detail, or that of its reason when it gave no detail. */
    public EligibilityAssert<E, S, T> hasExplanation(@NonNull String expectedExplanation) {
        Checks.equal(CONTEXT, FixedProperty.EXPLANATION, Optional.of(expectedExplanation), ineligible().explanation());
        return this;
    }

    /** The state the check read, which both variants report. */
    public EligibilityAssert<E, S, T> from(@NonNull S expected) {
        Eligibility<E, S, T> answer = Checks.subject(CONTEXT, FixedProperty.FROM, expected, actual);
        Checks.equal(CONTEXT, FixedProperty.FROM, expected, answer.from());
        return this;
    }

    /** The identifier the check asked about, which both variants report. */
    public EligibilityAssert<E, S, T> transition(@NonNull T expected) {
        Eligibility<E, S, T> answer = Checks.subject(CONTEXT, FixedProperty.TRANSITION, expected, actual);
        Checks.equal(CONTEXT, FixedProperty.TRANSITION, expected, answer.transition());
        return this;
    }

    /** The subject as its refusal, once it is known to be an ineligible answer, so the unwrapping cannot be empty. */
    private Eligibility.Ineligible<E, S, T> ineligible() {
        Checks.narrow(CONTEXT, FixedProperty.VARIANT, Eligibility.Ineligible.class, actual);
        return actual.asIneligible().orElseThrow();
    }
}
