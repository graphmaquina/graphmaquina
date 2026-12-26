package io.github.graphmaquina.dsl;

import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * Structural model of a machine by names only: its states, its catalogue of transition identifiers, the edges
 * that were actually declared, the policies, the watches, the sub-machines and the automatic orders. The DSL builds it from its drafts and
 * the annotation processor from the annotations, so the same validator runs in {@code build()} and in javac, each time
 * only once that producer has found no problem of its own. There is no expected number of pairs and no index by
 * endpoints. The constructor refuses, with {@link IllegalArgumentException}, an empty state list, a repeated state or
 * identifier and any name that is not one of them, the identifiers that an edge's recovery rules name, whether they
 * continue or not, the state a sub-machine is bound to, the identifiers its exits name, and the state and the
 * identifiers of an automatic order included. The states a sub-machine's exits are declared
 * on and its terminal states are names of the child, which this outline does not hold, so the constructor does not
 * check them. Everything else, invalid combinations included, is left for the validator to report.
 *
 * @param name the machine's display name
 * @param states state names, in declaration order
 * @param catalog transition identifier names, in declaration order
 * @param initial the initial state
 * @param terminals states that accept no outgoing edge
 * @param cycleAllowed states authorised to take part in a cycle
 * @param transitions the declared edges, in the order the producer lists them: the DSL by origin, then
 *     identifier, then destination
 * @param policies the rejection policies; both producers give one to each state that declares one or is terminal,
 *     and none to any other state
 * @param watches the declared watches
 * @param submachines the declared sub-machine bindings, in the order the producer lists them: both producers in
 *     declaration order; a state may appear more than once, which the validator reports
 * @param automaticOrders every {@code automaticOrder} declared, in declaration order; a state may appear more than
 *     once, which the validator reports
 * @param automaticChain when the machine takes its automatic edges; the producers that declare nothing give
 *     {@link AutomaticChain#AFTER_COMMIT}
 */
public record MachineOutline(@NonNull MachineName name, @NonNull List<StateName> states,
                             @NonNull List<TransitionName> catalog, @NonNull StateName initial,
                             @NonNull Set<StateName> terminals, @NonNull Set<StateName> cycleAllowed,
                             @NonNull List<TransitionOutline> transitions, @NonNull List<PolicyOutline> policies,
                             @NonNull List<WatchOutline> watches, @NonNull List<SubmachineOutline> submachines,
                             @NonNull List<AutomaticOrderOutline> automaticOrders,
                             @NonNull AutomaticChain automaticChain) {

    /** What a name of the outline is declared as, in the words the refusal of an unknown one uses. */
    @RequiredArgsConstructor
    private enum Role {
        INITIAL("initial"),
        TERMINAL("terminal"),
        ALLOWS_CYCLE("allowsCycle"),
        EDGE_ORIGIN("transition.from"),
        EDGE_DESTINATION("transition.to"),
        EDGE_IDENTIFIER("transition.id"),
        ON_FAILURE("transition.onFailure"),
        RECOVERY("transition.recovery"),
        CONTINUING_RECOVERY("transition.continuingRecovery"),
        POLICY_STATE("policy.state"),
        POLICY_REJECTION("policy.reject"),
        WATCH_STATE("watch.state"),
        WATCH_TRANSITION("watch.transition"),
        SUBMACHINE_STATE("submachine.state"),
        SUBMACHINE_EXIT("submachine.exit"),
        ORDER_STATE("automaticOrder.state"),
        ORDER_TRANSITION("automaticOrder.transition");

        private final String description;
    }

    public MachineOutline {
        states = List.copyOf(states);
        catalog = List.copyOf(catalog);
        terminals = Set.copyOf(terminals);
        cycleAllowed = Set.copyOf(cycleAllowed);
        transitions = List.copyOf(transitions);
        policies = List.copyOf(policies);
        watches = List.copyOf(watches);
        submachines = List.copyOf(submachines);
        automaticOrders = List.copyOf(automaticOrders);
        Set<StateName> stateNames = new HashSet<>(states);
        Set<TransitionName> transitionNames = new HashSet<>(catalog);
        if (states.isEmpty() || stateNames.size() != states.size()) {
            throw new IllegalArgumentException(name + ": states must be non-empty and distinct");
        }
        if (transitionNames.size() != catalog.size()) {
            throw new IllegalArgumentException(name + ": transition identifiers must be distinct");
        }
        requireDeclared(name, states, stateNames, initial, Role.INITIAL);
        for (StateName terminal : terminals) {
            requireDeclared(name, states, stateNames, terminal, Role.TERMINAL);
        }
        for (StateName state : cycleAllowed) {
            requireDeclared(name, states, stateNames, state, Role.ALLOWS_CYCLE);
        }
        requireEdgeNames(name, states, stateNames, catalog, transitionNames, transitions);
        requirePolicyNames(name, states, stateNames, catalog, transitionNames, policies);
        requireWatchNames(name, states, stateNames, catalog, transitionNames, watches);
        requireSubmachineNames(name, states, stateNames, catalog, transitionNames, submachines);
        requireOrderNames(name, states, stateNames, catalog, transitionNames, automaticOrders);
    }

    /** Refuses an edge that names a state or an identifier the outline lacks, onFailure and recoveries included. */
    private static void requireEdgeNames(MachineName name, List<StateName> states, Set<StateName> stateNames,
            List<TransitionName> catalog, Set<TransitionName> transitionNames, List<TransitionOutline> transitions) {
        for (TransitionOutline edge : transitions) {
            requireDeclared(name, states, stateNames, edge.from(), Role.EDGE_ORIGIN);
            requireDeclared(name, states, stateNames, edge.to(), Role.EDGE_DESTINATION);
            requireDeclared(name, catalog, transitionNames, edge.transition(), Role.EDGE_IDENTIFIER);
            if (edge.onFailure().isPresent()) {
                requireDeclared(name, catalog, transitionNames, edge.onFailure().get(), Role.ON_FAILURE);
            }
            for (TransitionName recovery : edge.recoveryTransitions()) {
                requireDeclared(name, catalog, transitionNames, recovery, Role.RECOVERY);
            }
            for (TransitionName continuing : edge.continuingRecoveries()) {
                requireDeclared(name, catalog, transitionNames, continuing, Role.CONTINUING_RECOVERY);
            }
        }
    }

    /** Refuses a policy whose state, or an identifier it rejects, the outline lacks. */
    private static void requirePolicyNames(MachineName name, List<StateName> states, Set<StateName> stateNames,
            List<TransitionName> catalog, Set<TransitionName> transitionNames, List<PolicyOutline> policies) {
        for (PolicyOutline policy : policies) {
            requireDeclared(name, states, stateNames, policy.state(), Role.POLICY_STATE);
            for (TransitionName rejected : policy.rejectionReasons().keySet()) {
                requireDeclared(name, catalog, transitionNames, rejected, Role.POLICY_REJECTION);
            }
        }
    }

    /** Refuses a watch whose state, or an identifier its rules select, the outline lacks. */
    private static void requireWatchNames(MachineName name, List<StateName> states, Set<StateName> stateNames,
            List<TransitionName> catalog, Set<TransitionName> transitionNames, List<WatchOutline> watches) {
        for (WatchOutline watch : watches) {
            requireDeclared(name, states, stateNames, watch.state(), Role.WATCH_STATE);
            for (TransitionName transition : watch.transitions()) {
                requireDeclared(name, catalog, transitionNames, transition, Role.WATCH_TRANSITION);
            }
        }
    }

    /** Refuses a sub-machine whose bound state, or an identifier its exits name, the outline lacks. */
    private static void requireSubmachineNames(MachineName name, List<StateName> states, Set<StateName> stateNames,
            List<TransitionName> catalog, Set<TransitionName> transitionNames, List<SubmachineOutline> submachines) {
        for (SubmachineOutline submachine : submachines) {
            requireDeclared(name, states, stateNames, submachine.state(), Role.SUBMACHINE_STATE);
            for (ExitOutline exit : submachine.exits()) {
                requireDeclared(name, catalog, transitionNames, exit.transition(), Role.SUBMACHINE_EXIT);
            }
        }
    }

    /** Refuses an automatic order whose state, or an identifier it names, the outline lacks. */
    private static void requireOrderNames(MachineName name, List<StateName> states, Set<StateName> stateNames,
            List<TransitionName> catalog, Set<TransitionName> transitionNames,
            List<AutomaticOrderOutline> automaticOrders) {
        for (AutomaticOrderOutline order : automaticOrders) {
            requireDeclared(name, states, stateNames, order.state(), Role.ORDER_STATE);
            for (TransitionName transition : order.transitions()) {
                requireDeclared(name, catalog, transitionNames, transition, Role.ORDER_TRANSITION);
            }
        }
    }

    /** An outline that declares no automatic chain, so {@link AutomaticChain#AFTER_COMMIT}. */
    public MachineOutline(MachineName name, List<StateName> states, List<TransitionName> catalog, StateName initial,
                          Set<StateName> terminals, Set<StateName> cycleAllowed,
                          List<TransitionOutline> transitions, List<PolicyOutline> policies,
                          List<WatchOutline> watches, List<SubmachineOutline> submachines,
                          List<AutomaticOrderOutline> automaticOrders) {
        this(name, states, catalog, initial, terminals, cycleAllowed, transitions, policies, watches, submachines,
                automaticOrders, AutomaticChain.AFTER_COMMIT);
    }

    /** An outline that declares no sub-machine and no automatic order. */
    public MachineOutline(MachineName name, List<StateName> states, List<TransitionName> catalog, StateName initial,
                          Set<StateName> terminals, Set<StateName> cycleAllowed,
                          List<TransitionOutline> transitions, List<PolicyOutline> policies,
                          List<WatchOutline> watches) {
        this(name, states, catalog, initial, terminals, cycleAllowed, transitions, policies, watches, List.of(),
                List.of());
    }

    /** Refuses {@code named}, which the outline names as {@code role}, unless it is one of {@code declared}. */
    private static <N> void requireDeclared(MachineName name, List<N> declared, Set<N> names, N named, Role role) {
        if (!names.contains(named)) {
            throw new IllegalArgumentException(
                    name + ": " + role.description + " " + named + " is not one of " + declared);
        }
    }

    public int indexOf(StateName state) {
        return states.indexOf(state);
    }

    public int indexOfTransition(TransitionName transition) {
        return catalog.indexOf(transition);
    }

    /** The edges leaving {@code state}, in the order of {@link #transitions()}. */
    public List<TransitionOutline> outgoing(@NonNull StateName state) {
        List<TransitionOutline> leaving = new ArrayList<>();
        for (TransitionOutline edge : transitions) {
            if (edge.from().equals(state)) {
                leaving.add(edge);
            }
        }
        return List.copyOf(leaving);
    }
}
