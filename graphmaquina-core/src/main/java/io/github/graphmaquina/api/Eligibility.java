package io.github.graphmaquina.api;

import io.github.graphmaquina.internal.Reasons;
import io.github.graphmaquina.name.GuardName;
import java.util.Optional;
import lombok.NonNull;

/**
 * The answer of {@link StateMachine#eligibility} to whether a request is eligible: {@link Eligible} when it is,
 * {@link Ineligible} when it is not. Both variants report the entity, the state the check read and the identifier it
 * asked about, and neither reports a destination: a rejection reports none, and an eligible answer that named one
 * would read as a promise the check does not make. {@link #explanation()} words the refusal of an ineligible answer and
 * is empty for an eligible one. {@code asEligible()} and {@code asIneligible()} return the answer as that variant,
 * with its type arguments, or empty for the other one.
 */
public sealed interface Eligibility<E, S extends Enum<S>, T extends Enum<T>>
        permits Eligibility.Eligible, Eligibility.Ineligible {

    E entity();

    /** The state the entity was in when the check read it. */
    S from();

    /** The identifier the check asked about. */
    T transition();

    /** Whether this is an {@link Eligible} answer. */
    boolean isEligible();

    /**
     * The refusal of an ineligible answer in words: the text of the guard's detail when it gave one, and that of the
     * reason otherwise. Empty for an eligible answer.
     */
    Optional<String> explanation();

    default Optional<Eligible<E, S, T>> asEligible() {
        return Optional.empty();
    }

    default Optional<Ineligible<E, S, T>> asIneligible() {
        return Optional.empty();
    }

    /** The request is eligible: no refusal applies to it from {@code from}. */
    record Eligible<E, S extends Enum<S>, T extends Enum<T>>(
            @NonNull E entity, @NonNull S from, @NonNull T transition) implements Eligibility<E, S, T> {

        @Override
        public boolean isEligible() {
            return true;
        }

        @Override
        public Optional<String> explanation() {
            return Optional.empty();
        }

        @Override
        public Optional<Eligible<E, S, T>> asEligible() {
            return Optional.of(this);
        }
    }

    /**
     * The request is not eligible, for the reason {@code kind} names, the kinds of a rejection: no edge it may take
     * leaves {@code from} with that identifier, as {@link RejectionKind#NO_TRANSITION} says, a guard refuses it, the
     * entity is a sub-machine whose parent does not hold it, or the identifier is an exit of the sub-machine bound to
     * {@code from}. {@code guard} names the guard that refuses it, and {@code detail} is what that guard gave with its
     * reason, if anything; both are empty for every other kind. The constructor refuses a guard and a detail that do
     * not match the kind, with the messages of {@link Outcome.Rejected}.
     * An advance that admitted no automatic edge lists one of these per edge it tried, in
     * {@link Outcome.Ignored#rejections()}, and so does a choice that admitted none of its candidates, one per
     * candidate: the identifier, the state its step read, and the reason, the detail, the kind and the guard of its
     * rejection, as execute's step would report them. A {@link ChoiceEligibility} lists them too.
     */
    record Ineligible<E, S extends Enum<S>, T extends Enum<T>>(
            @NonNull E entity, @NonNull S from, @NonNull T transition, @NonNull RejectionReason reason,
            @NonNull Optional<RejectionDetail<?>> detail,
            @NonNull RejectionKind kind,
            @NonNull Optional<GuardName> guard) implements Eligibility<E, S, T> {
        public Ineligible {
            Rejections.check(detail, kind, guard);
        }

        /** The reason as a constant of {@code type}; empty for another enum's and for one the library words. */
        public <R extends Enum<R> & RejectionReason> Optional<R> reason(@NonNull Class<R> type) {
            return Rejections.reason(reason, type);
        }

        /** The detail as a {@code type}; empty when the refusal has none or has one of another type. */
        public <D extends RejectionDetail<?>> Optional<D> detail(@NonNull Class<D> type) {
            return Rejections.detail(detail, type);
        }

        @Override
        public boolean isEligible() {
            return false;
        }

        @Override
        public Optional<String> explanation() {
            return Optional.of(Reasons.text(reason, detail));
        }

        @Override
        public Optional<Ineligible<E, S, T>> asIneligible() {
            return Optional.of(this);
        }
    }
}
