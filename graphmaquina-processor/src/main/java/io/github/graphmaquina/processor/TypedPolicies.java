package io.github.graphmaquina.processor;

import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.AutomaticOrder;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Definition;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Reject;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.StatePolicy;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.dsl.EdgeKey;
import io.github.graphmaquina.internal.DiagnosticMessages;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.AutomaticOrderModel;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.RejectionModel;
import io.github.graphmaquina.processor.model.StatePolicyModel;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Reads what a facade declares about its states rather than about its edges: the policy that words the refusals of a
 * state, the identifiers a state refuses for a reason of their own, the order in which a state tries its automatic
 * edges, and the chain in which those edges follow one another. All but the chain, which the {@code Definition} holds,
 * are read from {@code declarations}, the annotations of that kind the facade carries of its own vocabulary.
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class TypedPolicies {

    private final Annotations annotations;
    private final Diagnostics diagnostics;

    /**
     * The policy of each state: the reason every identifier it declares no edge for is refused with. One
     * {@code StatePolicy} may name several states, each of which gets its reason; a state named a second time, in the
     * same policy or another one, is {@code SG102} at that name, and a blank reason {@code SG103} once per policy. A
     * policy that names no state words no state's refusals, and a state left without one is {@code SG701}.
     */
    List<StatePolicyModel> policies(TypeElement type, List<AnnotationMirror> declarations, MachineTypes types) {
        List<StatePolicyModel> policies = new ArrayList<>();
        Set<StateName> declared = new LinkedHashSet<>();
        for (AnnotationMirror policy : declarations) {
            Annotations.Values<StatePolicy> written = annotations.values(policy);
            Optional<AnnotationValue> declaredReason = written.find(StatePolicy.OTHERWISE);
            if (written.find(StatePolicy.STATE).isEmpty() || declaredReason.isEmpty()) {
                // javac refuses a StatePolicy that omits an element it requires, and leaves that element out.
                continue;
            }
            List<AnnotationValue> values = written.array(StatePolicy.STATE);
            Optional<List<StateName>> states = TypedValues.states(values, types);
            if (states.isEmpty() || !(declaredReason.get().getValue() instanceof String reason)) {
                continue;
            }
            if (reason.isBlank() && !states.get().isEmpty()) {
                DiagnosticAnchor.of(type, policy, declaredReason.get()).report(diagnostics, DiagnosticCode.SG103,
                        DiagnosticMessages.describeBlankPolicy(states.get()));
                continue;
            }
            for (int index = 0; index < states.get().size(); index++) {
                StateName state = states.get().get(index);
                if (declared.add(state)) {
                    policies.add(new StatePolicyModel(state, reason));
                } else {
                    DiagnosticAnchor.of(type, policy, values.get(index)).report(diagnostics, DiagnosticCode.SG102,
                            DiagnosticMessages.describeSecondPolicy(state));
                }
            }
        }
        return policies;
    }

    /**
     * The orders the facade declares, each with the state it orders and the identifiers it names. An order javac
     * left a value out of is skipped: javac has already refused it. Whether an order is the one its state needs is a
     * question about the whole graph, which its outline answers.
     */
    List<AutomaticOrderModel> automaticOrders(List<AnnotationMirror> declarations, MachineTypes types) {
        List<AutomaticOrderModel> orders = new ArrayList<>();
        for (AnnotationMirror order : declarations) {
            Annotations.Values<AutomaticOrder> written = annotations.values(order);
            Optional<AnnotationValue> declaredFrom = written.find(AutomaticOrder.FROM);
            Optional<AnnotationValue> declaredTransitions = written.find(AutomaticOrder.TRANSITIONS);
            if (declaredFrom.isEmpty() || declaredTransitions.isEmpty()) {
                continue;
            }
            Optional<StateName> from = TypedValues.state(declaredFrom.get(), types);
            Optional<List<TransitionName>> identifiers = TypedValues.transitions(
                    written.array(AutomaticOrder.TRANSITIONS), types);
            if (from.isPresent() && identifiers.isPresent()) {
                orders.add(new AutomaticOrderModel(from.get(), identifiers.get(), order));
            }
        }
        return orders;
    }

    /**
     * The chain the {@code Definition} whose values are {@code written} declares, and the default when javac could not
     * read the value, which it has already reported.
     */
    static AutomaticChain automaticChain(Annotations.Values<Definition> written) {
        return written.find(Definition.AUTOMATIC_CHAIN)
                .filter((AnnotationValue value) -> value.getValue() instanceof VariableElement)
                .map((AnnotationValue value) -> TypedValues.enumConstant(value, AutomaticChain.class))
                .orElse(AutomaticChain.AFTER_COMMIT);
    }

    /** The identifiers the facade refuses from a state, each with the reason it is refused for. */
    List<RejectionModel> rejections(TypeElement type, List<AnnotationMirror> declarations, MachineTypes types) {
        List<RejectionModel> rejections = new ArrayList<>();
        Set<EdgeKey> declared = new LinkedHashSet<>();
        for (AnnotationMirror reject : declarations) {
            Annotations.Values<Reject> written = annotations.values(reject);
            Optional<AnnotationValue> declaredFrom = written.find(Reject.FROM);
            Optional<AnnotationValue> declaredTransition = written.find(Reject.TRANSITION);
            Optional<AnnotationValue> declaredReason = written.find(Reject.REASON);
            if (declaredFrom.isEmpty() || declaredTransition.isEmpty() || declaredReason.isEmpty()) {
                continue;
            }
            Optional<StateName> from = TypedValues.state(declaredFrom.get(), types);
            Optional<TransitionName> transition = TypedValues.transition(declaredTransition.get(), types);
            if (from.isEmpty() || transition.isEmpty() || !(declaredReason.get().getValue() instanceof String reason)) {
                continue;
            }
            if (!declared.add(new EdgeKey(from.get(), transition.get()))) {
                DiagnosticAnchor.of(type, reject, declaredTransition.get()).report(diagnostics, DiagnosticCode.SG102,
                        DiagnosticMessages.describeSecondRejection(from.get(), transition.get()));
                continue;
            }
            if (reason.isBlank()) {
                DiagnosticAnchor.of(type, reject, declaredReason.get()).report(diagnostics, DiagnosticCode.SG103,
                        DiagnosticMessages.describeBlankRejection(from.get(), transition.get()));
                continue;
            }
            rejections.add(new RejectionModel(from.get(), transition.get(), reason));
        }
        return rejections;
    }
}
