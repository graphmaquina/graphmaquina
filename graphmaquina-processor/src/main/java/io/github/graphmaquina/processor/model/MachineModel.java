package io.github.graphmaquina.processor.model;

import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.name.StateName;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.lang.model.element.TypeElement;

/**
 * Everything the generators need about one machine declared with the vocabulary generated for it. The checks are
 * not among the operations: a check executes nothing, so it adds no edge and owns no identifier. Neither are the
 * choices: a choice runs, or checks, one of its candidates, which stay the edges their own declarations open, so it
 * adds no edge and owns no identifier either. The automatic orders are the {@code AutomaticOrder} declarations of the
 * interface, in declaration order, repeats included. The automatic chain is the one the {@code Definition}
 * declares.
 */
public record MachineModel(MachineTypes types, PackageName packageName, StateName initial,
                           List<StateName> terminals, List<StateName> cycleAllowed,
                           Property stateGetter, Property stateSetter, Property idGetter,
                           List<StatePolicyModel> policies, List<RejectionModel> rejections,
                           List<TransitionModel> transitions, List<OperationModel> operations,
                           List<WatchModel> watches, List<SubmachineModel> submachines, List<CheckModel> checks,
                           List<ChoiceModel> choices, List<AutomaticOrderModel> automaticOrders,
                           AutomaticChain automaticChain) {

    public MachineModel {
        terminals = List.copyOf(terminals);
        cycleAllowed = List.copyOf(cycleAllowed);
        policies = List.copyOf(policies);
        rejections = List.copyOf(rejections);
        transitions = List.copyOf(transitions);
        operations = List.copyOf(operations);
        watches = List.copyOf(watches);
        submachines = List.copyOf(submachines);
        checks = List.copyOf(checks);
        choices = List.copyOf(choices);
        automaticOrders = List.copyOf(automaticOrders);
    }

    public SimpleName facadeName() {
        return ElementNames.simple(types.facade());
    }

    /**
     * Every declared edge: the ones the interface declares itself first, then the operations', in declaration order.
     */
    public List<TransitionModel> allTransitions() {
        List<TransitionModel> all = new ArrayList<>(transitions);
        for (OperationModel operation : operations) {
            all.addAll(operation.transitions());
        }
        return all;
    }

    public boolean hasAsync() {
        for (TransitionModel transition : allTransitions()) {
            if (transition.async()) {
                return true;
            }
        }
        return false;
    }

    /**
     * The enum of each reason a policy or a rejection gives, policies first, in declaration order and with repeats: a
     * machine has one, which its marker names.
     */
    public List<TypeElement> reasonTypes() {
        return Stream.concat(policies.stream().map(StatePolicyModel::otherwise),
                rejections.stream().map(RejectionModel::reason)).map(ReasonConstant::type).toList();
    }

    /**
     * The distinct machines this machine binds as sub-machines, in order of first appearance among its
     * {@code submachines}: the companion's {@code graph(...)} takes the definition of each, in this order.
     */
    public List<MachineTypes> children() {
        List<MachineTypes> children = new ArrayList<>();
        for (SubmachineModel submachine : submachines) {
            boolean known = false;
            for (MachineTypes child : children) {
                if (child.facade().getQualifiedName().contentEquals(submachine.child().facade().getQualifiedName())) {
                    known = true;
                }
            }
            if (!known) {
                children.add(submachine.child());
            }
        }
        return children;
    }

    /**
     * The classes with at least one instance member the companion calls, in order of first appearance and without
     * repeats: those of the edges the interface declares itself, then those of the watches, watch by watch its
     * conditions and then its owner lookup, then the operations', then the lookups of the sub-machines.
     */
    public List<TypeElement> instanceDependencies() {
        List<TypeElement> owners = new ArrayList<>();
        List<Binding> bindings = new ArrayList<>();
        for (TransitionModel transition : transitions) {
            bindings.addAll(transition.bindings());
        }
        for (WatchModel watch : watches) {
            bindings.addAll(watch.bindings());
        }
        for (OperationModel operation : operations) {
            for (TransitionModel transition : operation.transitions()) {
                bindings.addAll(transition.bindings());
            }
        }
        for (SubmachineModel submachine : submachines) {
            submachine.parentLookup().ifPresent(bindings::add);
        }
        for (Binding binding : bindings) {
            if (binding.isStatic()) {
                continue;
            }
            boolean known = false;
            for (TypeElement owner : owners) {
                if (owner.getQualifiedName().contentEquals(binding.owner().getQualifiedName())) {
                    known = true;
                }
            }
            if (!known) {
                owners.add(binding.owner());
            }
        }
        return owners;
    }
}
