package io.github.graphmaquina.dsl;

import io.github.graphmaquina.api.WatchRule;
import io.github.graphmaquina.api.WatchSpec;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.ArrayList;
import java.util.List;
import lombok.NonNull;

/** The watch of one state, by names: only the identifiers its rules execute matter structurally. */
public record WatchOutline(@NonNull StateName state, @NonNull List<TransitionName> transitions) {

    public WatchOutline {
        transitions = List.copyOf(transitions);
    }

    /** The outline of {@code watch}: its state, and the identifier each of its rules executes, in order. */
    static WatchOutline of(WatchSpec<?, ?, ?, ?, ?, ?> watch) {
        List<TransitionName> executed = new ArrayList<>();
        for (WatchRule<?, ?, ?, ?, ?, ?> rule : watch.rules()) {
            executed.add(TransitionName.of(rule.transition()));
        }
        return new WatchOutline(StateName.of(watch.state()), executed);
    }
}
