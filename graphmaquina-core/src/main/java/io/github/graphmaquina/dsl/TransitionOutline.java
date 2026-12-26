package io.github.graphmaquina.dsl;

import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.internal.EdgeTexts;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import java.util.Optional;
import lombok.NonNull;

/**
 * One edge of a {@link MachineOutline}, by names: enough for the structural checks, nothing about code.
 * It holds whatever the DSL or the processor normalised, invalid combinations included, so that
 * {@link MachineOutlineValidator} can answer with a positioned code instead of a thrown constructor.
 *
 * @param from origin state name
 * @param transition identifier name
 * @param to destination state name
 * @param kind whether the edge runs an action
 * @param onFailure the identifier its {@code onFailure} names, when it declares one
 * @param recoveryTransitions the identifiers its recovery rules name, copied in declaration order; an identifier
 *     appears once per rule that names it
 * @param guarded whether the edge declares at least one guard
 * @param automatic whether the edge is declared as automatic
 * @param onFailureContinues whether the {@code onFailure} route is declared as a continuing one; it only counts
 *     when {@code onFailure} is present
 * @param continuingRecoveries the identifiers that at least one continuing recovery rule of the edge names, in
 *     declaration order and without repeats; each one is also in {@code recoveryTransitions}
 * @param gate whether the edge is declared as a gate
 * @param external whether the edge is declared as external
 * @param hooked whether the edge declares a hook of its own; a default hook it would inherit does not count
 */
public record TransitionOutline(@NonNull StateName from, @NonNull TransitionName transition, @NonNull StateName to,
                                @NonNull TransitionKind kind, @NonNull Optional<TransitionName> onFailure,
                                @NonNull List<TransitionName> recoveryTransitions, boolean guarded, boolean automatic,
                                boolean onFailureContinues, @NonNull List<TransitionName> continuingRecoveries,
                                boolean gate, boolean external, boolean hooked) {

    /** Copies {@code recoveryTransitions}, keeping its order and its repeats, and {@code continuingRecoveries}. */
    public TransitionOutline {
        recoveryTransitions = List.copyOf(recoveryTransitions);
        continuingRecoveries = List.copyOf(continuingRecoveries);
    }

    /** An ordinary edge, neither a gate nor external, that declares no hook of its own. */
    public TransitionOutline(StateName from, TransitionName transition, StateName to, TransitionKind kind,
                             Optional<TransitionName> onFailure, List<TransitionName> recoveryTransitions,
                             boolean guarded, boolean automatic, boolean onFailureContinues,
                             List<TransitionName> continuingRecoveries) {
        this(from, transition, to, kind, onFailure, recoveryTransitions, guarded, automatic, onFailureContinues,
                continuingRecoveries, false, false, false);
    }

    /** An edge that declares no recovery rule, no guard, and is not automatic. */
    public TransitionOutline(StateName from, TransitionName transition, StateName to, TransitionKind kind,
                             Optional<TransitionName> onFailure) {
        this(from, transition, to, kind, onFailure, List.of(), false, false, false, List.of());
    }

    /** The key that must be unique within the machine. */
    public EdgeKey key() {
        return new EdgeKey(from, transition);
    }

    /** {@code FROM -ID-> TO}, the form diagnostics use. */
    public String describe() {
        return EdgeTexts.describe(from, transition, to);
    }
}
