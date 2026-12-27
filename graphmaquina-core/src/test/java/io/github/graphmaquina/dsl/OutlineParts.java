package io.github.graphmaquina.dsl;

import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The edges and policies that the tests of the outline validator declare most, made from typed names. */
final class OutlineParts {

    /** The machine of the smallest outlines. */
    static final MachineName MACHINE = new MachineName("M");

    private OutlineParts() { }

    /** A plain edge: no action, no failure route. */
    static TransitionOutline move(StateName from, TransitionName transition, StateName to) {
        return new TransitionOutline(from, transition, to, TransitionKind.MOVE, Optional.empty());
    }

    /** An edge with an action and no recovery rule. */
    static TransitionOutline action(StateName from, TransitionName transition, StateName to,
            Optional<TransitionName> onFailure) {
        return new TransitionOutline(from, transition, to, TransitionKind.ACTION, onFailure);
    }

    /** An edge of {@code kind} with one recovery rule per name in {@code recoveries}. */
    static TransitionOutline recovering(StateName from, TransitionName transition, StateName to, TransitionKind kind,
            Optional<TransitionName> onFailure, TransitionName... recoveries) {
        return new TransitionOutline(from, transition, to, kind, onFailure, List.of(recoveries), false, false, false,
                List.of());
    }

    /** One policy per state, in order, that rejects no identifier by name. */
    static List<PolicyOutline> policies(List<StateName> states) {
        return states.stream()
                .map((StateName state) -> new PolicyOutline(state, state + " rejects the rest", Map.of())).toList();
    }
}
