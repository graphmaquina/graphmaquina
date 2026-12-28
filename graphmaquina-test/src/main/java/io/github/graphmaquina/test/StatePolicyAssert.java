package io.github.graphmaquina.test;

import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StatePolicy;
import io.github.graphmaquina.test.internal.Checks;
import java.util.Optional;
import java.util.function.Function;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * Chainable, typed assertion over the rejection policy of one state, obtained from
 * {@link GraphAssert#policy(Enum)}. A policy is not an edge and never becomes one: it only says what a
 * request with no edge from that state is told. {@link #hasDefaultReason(RejectionReason)} reads the reason
 * used for any identifier without one of its own, and {@link #rejects(Enum, RejectionReason)} the reason declared for
 * a single identifier.
 *
 * @param <S> state enum of the machine
 * @param <T> transition identifier enum of the machine
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class StatePolicyAssert<S extends Enum<S>, T extends Enum<T>> {

    private final ViewContext context;

    /** The machine's catalogue, so a foreign identifier is refused; null only when there is no definition. */
    private final Class<T> transitions;

    private final StatePolicy<S, T> actual;
    private final Function<T, Optional<S>> transitionTarget;

    /**
     * The reason given for every identifier the policy does not name on its own. A terminal state that declares no
     * policy answers with a reason the library words itself, which is no constant: check its text, as
     * {@code definition.policy(DONE).otherwise().text()} gives it.
     */
    public StatePolicyAssert<S, T> hasDefaultReason(@NonNull RejectionReason expectedReason) {
        StatePolicy<S, T> policy = Checks.subject(context, FixedProperty.DEFAULT_REASON, expectedReason, actual);
        Checks.equal(context, FixedProperty.DEFAULT_REASON, expectedReason, policy.otherwise());
        return this;
    }

    /**
     * The reason this state gives {@code transition} alone. An identifier the policy does not name falls
     * back to the default, so this expectation is satisfied by the default too — which is exactly
     * what the engine would report for that request when no edge exists. An existing edge fails this
     * assertion regardless of its guards or the policy's reason. An identifier that is not in the machine's catalogue
     * at all is a different matter: it would fall back to the default without ever having been declarable,
     * so it is refused as a programming error rather than quietly accepted.
     */
    public StatePolicyAssert<S, T> rejects(@NonNull T transition, @NonNull RejectionReason expectedReason) {
        if (transitions != null) {
            GraphAssert.requireDeclaredTransition(transitions, transition);
        }
        ViewContext where = context.about(transition);
        StatePolicy<S, T> policy = Checks.subject(where, FixedProperty.REASON, expectedReason, actual);
        Checks.equal(where, FixedProperty.TRANSITION, Optional.empty(), transitionTarget.apply(transition));
        Checks.equal(where, FixedProperty.REASON, expectedReason, policy.reasonFor(transition));
        return this;
    }
}
