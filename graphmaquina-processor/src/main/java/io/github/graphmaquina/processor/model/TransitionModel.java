package io.github.graphmaquina.processor.model;

import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.lang.model.type.TypeMirror;

/**
 * One declared edge of a graph, identified by {@code transitionId} and possibly leaving several origins.
 *
 * <p>{@code name} is what the runtime names the action of an ACTION edge by — the operation's own name, or the selected
 * action's when the interface declares the edge itself — and empty for a MOVE. {@code onFailure} is the identifier of
 * the edge the fallback recovers through, and {@code recoveries} are the recovery rules the edge declares, in
 * declaration order, each naming the identifier of the edge it recovers through. Every one of those identifiers is
 * resolved from this edge's origin, and none is a destination state.</p>
 *
 * <p>{@code automatic} marks an edge the engine attempts by itself, and {@code onFailureContinues} an
 * {@code onFailure} route that continues the chain of automatic attempts; it is only read together with an
 * {@code onFailure}. {@code gate} marks a self-loop that only a check asks, and {@code external} an edge another
 * system takes. The {@code afterCommit} of a gate or an external edge is only the hook it declares itself, never the
 * machine's default one.</p>
 */
public record TransitionModel(TransitionName transitionId, List<StateName> from, StateName to, TransitionKind kind,
                              Optional<ActionName> name, Optional<Binding> action, List<Binding> guards,
                              Optional<TransitionName> onFailure,
                              List<TypeMirror> failsOn, Optional<Duration> timeout, Optional<Binding> afterCommit,
                              List<RecoveryModel> recoveries, boolean automatic, boolean onFailureContinues,
                              boolean gate, boolean external) {

    public TransitionModel {
        from = List.copyOf(from);
        guards = List.copyOf(guards);
        failsOn = List.copyOf(failsOn);
        recoveries = List.copyOf(recoveries);
    }

    public boolean async() {
        if (action.isPresent() && action.get().async()) {
            return true;
        }
        for (Binding guard : guards) {
            if (guard.async()) {
                return true;
            }
        }
        return false;
    }

    public List<Binding> bindings() {
        List<Binding> all = new ArrayList<>();
        action.ifPresent(all::add);
        all.addAll(guards);
        afterCommit.ifPresent(all::add);
        return all;
    }
}
