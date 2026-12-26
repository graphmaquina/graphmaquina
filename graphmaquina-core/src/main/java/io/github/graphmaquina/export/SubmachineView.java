package io.github.graphmaquina.export;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import lombok.NonNull;

/**
 * The sub-machine bound to one state of a {@link GraphView}: the child's own view and the exit of each terminal.
 *
 * @param state the bound state
 * @param child the view of the child's graph, whose {@link GraphView#name() name} names the child machine
 * @param exits the parent identifier that each terminal state of the child selects, by names, in the order given;
 *     a null name is refused
 */
public record SubmachineView(@NonNull StateName state, @NonNull GraphView child,
                             @NonNull Map<StateName, TransitionName> exits) {

    public SubmachineView {
        Map<StateName, TransitionName> ordered = new LinkedHashMap<>();
        exits.forEach((StateName terminal, TransitionName exit) ->
                ordered.put(Objects.requireNonNull(terminal, "terminal"), Objects.requireNonNull(exit, "exit")));
        exits = Collections.unmodifiableMap(ordered);
    }
}
