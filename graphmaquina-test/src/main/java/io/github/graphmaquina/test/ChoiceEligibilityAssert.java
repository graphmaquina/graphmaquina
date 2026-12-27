package io.github.graphmaquina.test;

import io.github.graphmaquina.api.ChoiceEligibility;
import io.github.graphmaquina.test.internal.Checks;
import io.github.graphmaquina.test.internal.RootView;
import io.github.graphmaquina.test.internal.Wording.Wanted;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * Chainable, typed assertion over a {@link ChoiceEligibility}, the answer of a choice check: which of the caller's
 * candidates a choice would run now. Nothing ran and nothing was committed. One view serves both variants and every
 * expectation returns it, so a chain keeps its types.
 *
 * <p>{@link #chose(Enum)} asserts that the answer is {@code Chosen} and names that candidate, and
 * {@link #admittedNone()} that it is {@code NoneAdmitted}: each fails as an assertion on the variant on the other
 * one, never with a cast. {@link #from(Enum)} reads the state that both variants report, and {@link #rejections()} the
 * refusals that both hold, each read with the view of an ineligible answer: those of the candidates before the one
 * chosen, its {@code rejected}, empty when the first candidate is admitted, or those of every candidate, its
 * {@code rejections}.
 *
 * <p>A failure names the view {@code choice eligibility}, and a failure on a refusal names the component it was read
 * from. A null subject reaches the view untouched and fails, inspectably, on the first expectation called on it.
 *
 * @param <E> entity type of the machine
 * @param <S> state enum of the machine
 * @param <T> transition identifier enum of the machine
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class ChoiceEligibilityAssert<E, S extends Enum<S>, T extends Enum<T>> {

    private static final ViewContext CONTEXT = RootView.CHOICE_ELIGIBILITY.context();

    private final ChoiceEligibility<E, S, T> actual;

    /** The view over {@code actual}, which may be null and then fails on the first expectation called on it. */
    public static <E, S extends Enum<S>, T extends Enum<T>> ChoiceEligibilityAssert<E, S, T> assertThat(
            ChoiceEligibility<E, S, T> actual) {
        return new ChoiceEligibilityAssert<>(actual);
    }

    /** A candidate was admitted, and it is {@code expected}: the one the choice would run. */
    public ChoiceEligibilityAssert<E, S, T> chose(@NonNull T expected) {
        Checks.narrow(CONTEXT, FixedProperty.VARIANT, ChoiceEligibility.Chosen.class, actual);
        Checks.equal(CONTEXT, FixedProperty.CHOSEN, expected, actual.chosen().orElseThrow());
        return this;
    }

    /** Every candidate was refused, so the choice would run none. */
    public ChoiceEligibilityAssert<E, S, T> admittedNone() {
        Checks.narrow(CONTEXT, FixedProperty.VARIANT, ChoiceEligibility.NoneAdmitted.class, actual);
        return this;
    }

    /** The state the check read, which both variants report: that of the first candidate when none is admitted. */
    public ChoiceEligibilityAssert<E, S, T> from(@NonNull S expected) {
        ChoiceEligibility<E, S, T> answer = Checks.subject(CONTEXT, FixedProperty.FROM, expected, actual);
        Checks.equal(CONTEXT, FixedProperty.FROM, expected, answer.from());
        return this;
    }

    /**
     * The refusals the answer holds, in the caller's order: the {@code rejected} of a {@code Chosen} answer, the
     * candidates refused before the one chosen, or the {@code rejections} of a {@code NoneAdmitted} one, every
     * candidate's.
     */
    public RejectionsAssert<E, S, T> rejections() {
        ChoiceEligibility<E, S, T> answer = Checks.subject(
                CONTEXT, FixedProperty.REJECTIONS, Wanted.AN_ANSWER_TO_READ, actual);
        Optional<ChoiceEligibility.Chosen<E, S, T>> chosen = answer.asChosen();
        return chosen.isPresent()
                ? new RejectionsAssert<>(CONTEXT.part(ViewPart.REJECTED), chosen.get().rejected())
                : new RejectionsAssert<>(CONTEXT.part(ViewPart.REJECTIONS),
                        answer.asNoneAdmitted().orElseThrow().rejections());
    }
}
