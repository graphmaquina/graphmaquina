package io.github.graphmaquina.processor;

import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.dsl.AutomaticOrderOutline;
import io.github.graphmaquina.dsl.ExitOutline;
import io.github.graphmaquina.dsl.MachineOutline;
import io.github.graphmaquina.dsl.PolicyOutline;
import io.github.graphmaquina.dsl.SubmachineOutline;
import io.github.graphmaquina.dsl.TransitionOutline;
import io.github.graphmaquina.dsl.WatchOutline;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.AutomaticOrderModel;
import io.github.graphmaquina.processor.model.MachineModel;
import io.github.graphmaquina.processor.model.RecoveryModel;
import io.github.graphmaquina.processor.model.RejectionModel;
import io.github.graphmaquina.processor.model.RuleModel;
import io.github.graphmaquina.processor.model.StatePolicyModel;
import io.github.graphmaquina.processor.model.SubmachineModel;
import io.github.graphmaquina.processor.model.TransitionModel;
import io.github.graphmaquina.processor.model.WatchModel;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns a model into the structural outline the DSL builds too: only the edges that were declared, each with the
 * identifiers its fallback and its recovery rules recover through, one policy per state that declares one or is
 * terminal, the identifiers each watch executes, each sub-machine with the terminal states of its child and its
 * exits as declared, and the automatic orders as declared. An edge carries whether it has guards, whether it is
 * automatic, whether its {@code onFailure} continues the chain, the identifiers its continuing recovery rules name,
 * whether it is a gate or external, and whether it has a hook, which for a gate or an external edge is only one it
 * declares itself. No pair is materialized.
 */
final class Outlines {

    private Outlines() { }

    static MachineOutline of(MachineModel model) {
        List<TransitionOutline> edges = new ArrayList<>();
        for (TransitionModel transition : model.allTransitions()) {
            List<TransitionName> recoveries = new ArrayList<>();
            Set<TransitionName> continuing = new LinkedHashSet<>();
            for (RecoveryModel recovery : transition.recoveries()) {
                recoveries.add(new TransitionName(recovery.transition()));
                if (recovery.continueChain()) {
                    continuing.add(new TransitionName(recovery.transition()));
                }
            }
            for (String from : transition.from()) {
                edges.add(new TransitionOutline(new StateName(from), new TransitionName(transition.transitionId()),
                        new StateName(transition.to()), transition.kind(),
                        transition.onFailure().map(TransitionName::new), recoveries, !transition.guards().isEmpty(),
                        transition.automatic(), transition.onFailureContinues(), List.copyOf(continuing),
                        transition.gate(), transition.external(), transition.afterCommit().isPresent()));
            }
        }
        List<WatchOutline> watches = new ArrayList<>();
        for (WatchModel watch : model.watches()) {
            List<TransitionName> executed = new ArrayList<>();
            for (RuleModel rule : watch.rules()) {
                executed.add(new TransitionName(rule.transition()));
            }
            watches.add(new WatchOutline(new StateName(watch.state()), executed));
        }
        List<SubmachineOutline> submachines = new ArrayList<>();
        for (SubmachineModel submachine : model.submachines()) {
            List<ExitOutline> exits = new ArrayList<>();
            for (SubmachineModel.Exit exit : submachine.exits()) {
                exits.add(new ExitOutline(new StateName(exit.on()), new TransitionName(exit.transition())));
            }
            submachines.add(new SubmachineOutline(new StateName(submachine.state()),
                    new MachineName(submachine.child().facade().getSimpleName().toString()),
                    states(submachine.childTerminals()), exits));
        }
        return new MachineOutline(new MachineName(model.facadeName()), states(model.types().stateNames()),
                transitions(model.types().transitionNames()), new StateName(model.initial()),
                Set.copyOf(states(model.terminals())), Set.copyOf(states(model.cycleAllowed())), edges,
                policies(model), watches, submachines, orders(model),
                AutomaticChain.valueOf(model.automaticChain()));
    }

    private static List<StateName> states(Collection<String> spellings) {
        return spellings.stream().map(StateName::new).toList();
    }

    private static List<TransitionName> transitions(Collection<String> spellings) {
        return spellings.stream().map(TransitionName::new).toList();
    }

    /** The orders as declared, in declaration order and repeats included, for the validator to judge. */
    private static List<AutomaticOrderOutline> orders(MachineModel model) {
        List<AutomaticOrderOutline> orders = new ArrayList<>();
        for (AutomaticOrderModel order : model.automaticOrders()) {
            orders.add(new AutomaticOrderOutline(new StateName(order.from()), transitions(order.transitions())));
        }
        return orders;
    }

    /**
     * One policy per state that declares one and per terminal state, which inherits the stable generated text.
     * A state that declares neither carries no policy, which is what {@code SG701} reports.
     */
    private static List<PolicyOutline> policies(MachineModel model) {
        Map<String, String> declared = new LinkedHashMap<>();
        for (StatePolicyModel policy : model.policies()) {
            declared.put(policy.state(), policy.otherwise());
        }
        Map<String, Map<TransitionName, String>> rejections = new LinkedHashMap<>();
        for (RejectionModel rejection : model.rejections()) {
            rejections.computeIfAbsent(rejection.from(), (String state) -> new LinkedHashMap<>())
                    .put(new TransitionName(rejection.transition()), rejection.reason());
        }
        List<PolicyOutline> policies = new ArrayList<>();
        for (String state : model.types().stateNames()) {
            String otherwise = declared.get(state);
            if (otherwise == null && !model.terminals().contains(state)) {
                continue;
            }
            StateName name = new StateName(state);
            policies.add(new PolicyOutline(name,
                    otherwise != null ? otherwise : PolicyOutline.terminalReason(name),
                    rejections.getOrDefault(state, Map.of())));
        }
        return policies;
    }
}
