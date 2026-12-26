package io.github.graphmaquina.export;

import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import java.util.Optional;
import lombok.NonNull;

/**
 * One declared edge seen only through names, so the renderer never depends on the entity or the enums. There is
 * no view of an absent edge: what was not declared is simply not here.
 *
 * @param from origin state name
 * @param transition identifier name
 * @param to destination state name
 * @param kind whether the edge runs an action
 * @param action the action's name, when it has one
 * @param guards the guards' names, in declaration order
 * @param async the edge's action or some guard is asynchronous
 * @param failureTransition the edge's fallback recovery identifier, its onFailure, when it declares one
 * @param watchText the watch rules of {@code from} that execute this identifier, rendered
 * @param recoveries the edge's recovery rules, in declaration order; empty when it declares none
 * @param automatic the edge is automatic
 * @param automaticPosition the 1-based place of an automatic edge in the declared order of its state, which a
 *     state has only when it holds two or more automatic edges; empty for a manual edge and for the only automatic
 *     edge of a state
 * @param failureContinues the edge's {@code onFailure} route is a continuing one
 * @param gate the edge is a gate, a self-loop that only a check asks
 * @param external the edge is external, one that another system takes
 */
public record TransitionView(@NonNull StateName from, @NonNull TransitionName transition, @NonNull StateName to,
                             @NonNull TransitionKind kind, @NonNull Optional<ActionName> action,
                             @NonNull List<GuardName> guards, boolean async,
                             @NonNull Optional<TransitionName> failureTransition,
                             @NonNull Optional<String> watchText,
                             @NonNull List<RecoveryView> recoveries, boolean automatic,
                             @NonNull Optional<Integer> automaticPosition, boolean failureContinues, boolean gate,
                             boolean external) {

    /** Copies guard names and recovery rules while keeping their declaration order. */
    public TransitionView {
        guards = List.copyOf(guards);
        recoveries = List.copyOf(recoveries);
    }

    /** The view of an edge that is neither a gate nor external. */
    public TransitionView(StateName from, TransitionName transition, StateName to, TransitionKind kind,
                          Optional<ActionName> action, List<GuardName> guards, boolean async,
                          Optional<TransitionName> failureTransition, Optional<String> watchText,
                          List<RecoveryView> recoveries, boolean automatic, Optional<Integer> automaticPosition,
                          boolean failureContinues) {
        this(from, transition, to, kind, action, guards, async, failureTransition, watchText, recoveries, automatic,
                automaticPosition, failureContinues, false, false);
    }

    /** The view of a manual edge that declares no recovery rule. */
    public TransitionView(StateName from, TransitionName transition, StateName to, TransitionKind kind,
                          Optional<ActionName> action, List<GuardName> guards, boolean async,
                          Optional<TransitionName> failureTransition, Optional<String> watchText) {
        this(from, transition, to, kind, action, guards, async, failureTransition, watchText, List.of(), false,
                Optional.empty(), false, false, false);
    }
}
