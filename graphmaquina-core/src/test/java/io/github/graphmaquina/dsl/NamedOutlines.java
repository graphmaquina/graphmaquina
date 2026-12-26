package io.github.graphmaquina.dsl;

import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * The outlines of the tests, written with plain text: each method makes the names and calls the constructor of the same
 * arity. A null argument reaches the constructor as null, so a test can pin how it is refused.
 */
final class NamedOutlines {

    private NamedOutlines() { }

    static MachineOutline machine(String name, List<String> states, List<String> catalog, String initial,
            Set<String> terminals, Set<String> cycleAllowed, List<TransitionOutline> transitions,
            List<PolicyOutline> policies, List<WatchOutline> watches) {
        return new MachineOutline(name(MachineName::new, name), states(states), transitions(catalog), state(initial),
                stateSet(terminals), stateSet(cycleAllowed), transitions, policies, watches);
    }

    static MachineOutline machine(String name, List<String> states, List<String> catalog, String initial,
            Set<String> terminals, Set<String> cycleAllowed, List<TransitionOutline> transitions,
            List<PolicyOutline> policies, List<WatchOutline> watches, List<SubmachineOutline> submachines,
            List<AutomaticOrderOutline> automaticOrders) {
        return new MachineOutline(name(MachineName::new, name), states(states), transitions(catalog), state(initial),
                stateSet(terminals), stateSet(cycleAllowed), transitions, policies, watches, submachines,
                automaticOrders);
    }

    static MachineOutline machine(String name, List<String> states, List<String> catalog, String initial,
            Set<String> terminals, Set<String> cycleAllowed, List<TransitionOutline> transitions,
            List<PolicyOutline> policies, List<WatchOutline> watches, List<SubmachineOutline> submachines,
            List<AutomaticOrderOutline> automaticOrders, AutomaticChain automaticChain) {
        return new MachineOutline(name(MachineName::new, name), states(states), transitions(catalog), state(initial),
                stateSet(terminals), stateSet(cycleAllowed), transitions, policies, watches, submachines,
                automaticOrders, automaticChain);
    }

    static TransitionOutline edge(String from, String transition, String to, TransitionKind kind,
            Optional<String> onFailure) {
        return new TransitionOutline(state(from), transition(transition), state(to), kind,
                onFailure.map(TransitionName::new));
    }

    static TransitionOutline edge(String from, String transition, String to, TransitionKind kind,
            Optional<String> onFailure, List<String> recoveryTransitions, boolean guarded, boolean automatic,
            boolean onFailureContinues, List<String> continuingRecoveries) {
        return new TransitionOutline(state(from), transition(transition), state(to), kind,
                onFailure.map(TransitionName::new), transitions(recoveryTransitions), guarded, automatic,
                onFailureContinues, transitions(continuingRecoveries));
    }

    static TransitionOutline edge(String from, String transition, String to, TransitionKind kind,
            Optional<String> onFailure, List<String> recoveryTransitions, boolean guarded, boolean automatic,
            boolean onFailureContinues, List<String> continuingRecoveries, boolean gate, boolean external,
            boolean hooked) {
        return new TransitionOutline(state(from), transition(transition), state(to), kind,
                onFailure.map(TransitionName::new), transitions(recoveryTransitions), guarded, automatic,
                onFailureContinues, transitions(continuingRecoveries), gate, external, hooked);
    }

    static PolicyOutline policy(String state, String otherwiseReason, Map<String, String> rejectionReasons) {
        Map<TransitionName, String> reasons = new LinkedHashMap<>();
        rejectionReasons.forEach((String transition, String reason) -> reasons.put(transition(transition), reason));
        return new PolicyOutline(state(state), otherwiseReason, reasons);
    }

    static WatchOutline watch(String state, List<String> transitions) {
        return new WatchOutline(state(state), transitions(transitions));
    }

    static SubmachineOutline submachine(String state, String child, List<String> childTerminals,
            List<ExitOutline> exits) {
        return new SubmachineOutline(state(state), name(MachineName::new, child), states(childTerminals), exits);
    }

    static ExitOutline exit(String terminal, String transition) {
        return new ExitOutline(state(terminal), transition(transition));
    }

    static AutomaticOrderOutline order(String state, List<String> transitions) {
        return new AutomaticOrderOutline(state(state), transitions(transitions));
    }

    static StateName state(String text) {
        return name(StateName::new, text);
    }

    static TransitionName transition(String text) {
        return name(TransitionName::new, text);
    }

    static List<StateName> states(Collection<String> texts) {
        return names(StateName::new, texts);
    }

    static List<TransitionName> transitions(Collection<String> texts) {
        return names(TransitionName::new, texts);
    }

    private static Set<StateName> stateSet(Set<String> texts) {
        return texts == null ? null : new LinkedHashSet<>(states(texts));
    }

    private static <N> N name(Function<String, N> type, String text) {
        return text == null ? null : type.apply(text);
    }

    private static <N> List<N> names(Function<String, N> type, Collection<String> texts) {
        if (texts == null) {
            return null;
        }
        List<N> names = new ArrayList<>();
        for (String text : texts) {
            names.add(name(type, text));
        }
        return names;
    }
}
