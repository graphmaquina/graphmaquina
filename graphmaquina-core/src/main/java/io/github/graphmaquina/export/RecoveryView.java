package io.github.graphmaquina.export;

import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import lombok.NonNull;

/**
 * One recovery rule of an edge. A view keeps the rules of its edge in the order they
 * were declared, which is no priority: the runtime routes a returned failure by its kind and a thrown one by the
 * most specific declared type, whatever the order, for the types the DSL and {@code RecoveryRule} admit.
 *
 * @param kind the failure kind
 * @param transition name of the recovery identifier, resolved from the edge's origin
 * @param failsOn the throwable types the rule admits, in declaration order; empty when only a
 *     returned failure of {@code kind} selects the rule
 * @param continues the rule is a continuing one: the chain of automatic attempts goes on after its recovery edge
 */
public record RecoveryView(@NonNull Class<? extends FailureKind> kind, @NonNull TransitionName transition,
                           @NonNull List<Class<? extends Throwable>> failsOn, boolean continues) {

    /** Copies the throwable types so later changes to the source list cannot change this view. */
    public RecoveryView {
        failsOn = List.copyOf(failsOn);
    }
}
