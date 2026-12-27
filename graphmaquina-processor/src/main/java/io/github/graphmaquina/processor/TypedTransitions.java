package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.GraphGuard;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Definition;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Recovery;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Transition;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.Binding;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.RecoveryModel;
import io.github.graphmaquina.processor.model.TransitionModel;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.type.TypeMirror;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Normalizes one {@code Transition} of the generated vocabulary into the {@link TransitionModel} the generators
 * read.
 *
 * <p>An edge is keyed by its identifier and its origin, so {@code id} is read first and never inferred: neither
 * the action's name nor the operation's Java name has any part in it. An absent action makes the edge a move
 * and a single one makes it an action; everything else is shared between the two.</p>
 *
 * <p>The {@code automatic} mark and the continuing failure routes are read as the flags they are. A continuing
 * {@code onFailure} without an {@code onFailure} is {@link AutomaticChecks}' to report, as is an automatic edge of an
 * operation that takes an input; the rest of the rules about them are the outline's.</p>
 *
 * <p>Every state and every identifier is read as the constant it is and checked against the machine's own enum
 * before its name is used, and every symbol is resolved to the method the generated code calls. No name reaches
 * the model without one of those two checks having accepted it first.</p>
 *
 * <p>The recovery rules of an edge are read from the nested {@code Recovery} values of its {@code recoveries}, in
 * declaration order, each with the values it was read from, and {@link StructuralChecks} reports a problem of one at
 * the value that is wrong: a throwable type a failsOn may not name, a kind that is not a failure kind, or a kind or a
 * type the edge declares twice. Rules on an edge that runs no action are reported where its {@code to} is. Whether a
 * rule's transition leaves every origin of the edge is a question about the whole graph, which its outline answers.
 * A rule whose kind or transition javac hands over unread is left out, since javac has already refused it: an
 * unresolved kind class reaches the processor this way. An unresolved transition constant does not, because javac stops
 * before annotation processing when an enum constant cannot be resolved. Unreadable class values are omitted from
 * both an edge's own failsOn and each rule's failsOn; retained types and annotation values stay aligned.</p>
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class TypedTransitions {

    private final StructuralChecks structure;
    private final AutomaticChecks automaticChecks;
    private final SymbolResolver symbols;
    private final TypedTimeouts timeouts;
    private final Annotations annotations;
    private final Diagnostics diagnostics;

    /**
     * The identifier {@code mirror} declares, or empty when javac could not read it as a constant of
     * {@code machine}.
     */
    Optional<TransitionName> identifier(AnnotationMirror mirror, MachineTypes machine) {
        return annotations.<Transition>values(mirror).find(Transition.ID)
                .flatMap((AnnotationValue value) -> TypedValues.transition(value, machine));
    }

    /**
     * The edge {@code mirror} declares on {@code element}, or empty when it has a problem, which was reported.
     * {@code operation} is the name of the method an operation declares it on, and is empty for a transition of the
     * interface itself, whose action is named after the method it selected. {@code defaultAfterCommit} is the hook the
     * enclosing machine declares as its default, used when this declaration names none of its own and is neither a gate
     * nor external, which this machine never commits.
     */
    Optional<TransitionModel> read(Element element, AnnotationMirror mirror, MachineTypes machine,
            Optional<MemberName> operation, Optional<Binding> defaultAfterCommit) {
        int before = diagnostics.errors();
        Annotations.Values<Transition> declared = annotations.values(mirror);
        Optional<AnnotationValue> declaredId = declared.find(Transition.ID);
        Optional<AnnotationValue> declaredFrom = declared.find(Transition.FROM);
        Optional<AnnotationValue> declaredTo = declared.find(Transition.TO);
        if (declaredId.isEmpty() || declaredFrom.isEmpty() || declaredTo.isEmpty()) {
            // javac refuses an annotation that omits an element it requires, and leaves that element out.
            return Optional.empty();
        }
        Optional<TransitionName> id = TypedValues.transition(declaredId.get(), machine);
        Optional<List<StateName>> from = origins(element, mirror, declared, declaredFrom.get(), machine);
        Optional<StateName> to = TypedValues.state(declaredTo.get(), machine);
        if (id.isEmpty() || from.isEmpty() || to.isEmpty()) {
            return Optional.empty();
        }

        Optional<AnnotationValue> declaredAction = single(element, mirror, declared, Transition.ACTION);
        Optional<Binding> action = declaredAction.flatMap((AnnotationValue value) ->
                resolve(value, Bindings.Role.ACTION, element, mirror, machine));
        List<Binding> guards = guards(element, mirror, declared, machine);
        Optional<AnnotationValue> declaredTimeout = single(element, mirror, declared, Transition.TIMEOUT);
        Optional<Duration> timeout = declaredTimeout.flatMap((AnnotationValue value) ->
                duration(value, element, mirror));
        Optional<TransitionName> onFailure = single(element, mirror, declared, Transition.ON_FAILURE)
                .flatMap((AnnotationValue value) -> TypedValues.transition(value, machine));
        List<AnnotationValue> failsOnValues = classValues(declared.array(Transition.FAILS_ON));
        List<TypeMirror> failsOn = classes(failsOnValues);
        structure.checkFailsOn(failsOn, failsOnValues, element, mirror);
        List<RecoveryModel> recoveries = recoveries(declared, machine);
        structure.checkRecoveries(recoveries, failsOn, failsOnValues, element, mirror);
        Optional<Binding> afterCommit = afterCommit(element, mirror, declared, Transition.AFTER_COMMIT, machine)
                .or(() -> flag(declared, Transition.GATE) || flag(declared, Transition.EXTERNAL) ? Optional.empty()
                        : defaultAfterCommit);

        structure.checkActionRequired(declaredAction.isPresent(), onFailure, failsOn, timeout,
                DiagnosticAnchor.of(element, mirror, declaredTo.get()));
        structure.checkRecoveriesNeedAction(declaredAction.isPresent(), recoveries,
                DiagnosticAnchor.of(element, mirror, declaredTo.get()));
        structure.checkAsyncTimeout(timeout, action,
                DiagnosticAnchor.of(element, mirror, declaredTimeout.orElse(declaredTo.get())));
        automaticChecks.checkContinuationHasRoute(flag(declared, Transition.ON_FAILURE_CONTINUES), onFailure,
                id.get(), from.get(), to.get(),
                DiagnosticAnchor.of(element, mirror, declared.value(Transition.ON_FAILURE_CONTINUES)));
        return diagnostics.errors() > before
                ? Optional.empty()
                : Optional.of(new TransitionModel(id.get(), from.get(), to.get(),
                        action.isPresent() ? TransitionKind.ACTION : TransitionKind.MOVE, name(action, operation),
                        action, guards, onFailure, failsOn, timeout, afterCommit, recoveries,
                        flag(declared, Transition.AUTOMATIC), flag(declared, Transition.ON_FAILURE_CONTINUES),
                        flag(declared, Transition.GATE), flag(declared, Transition.EXTERNAL)));
    }

    /** Whether the boolean {@code element} of {@code declared} holds {@code true}, its default being false. */
    private static <E extends AnnotationElement> boolean flag(Annotations.Values<E> declared, E element) {
        return declared.find(element).map(AnnotationValue::getValue).map(Boolean.TRUE::equals).orElse(false);
    }

    /**
     * The origins {@code mirror} declares on {@code element}, read from {@code declared}, its values, as constants of
     * the states of {@code machine}, or empty when one of them is not, which javac has refused; {@code SG507} at
     * {@code declaredFrom}, the value of its {@code from}, when it declares none.
     */
    private Optional<List<StateName>> origins(Element element, AnnotationMirror mirror,
            Annotations.Values<Transition> declared, AnnotationValue declaredFrom, MachineTypes machine) {
        List<AnnotationValue> fromValues = declared.array(Transition.FROM);
        structure.checkFrom(!fromValues.isEmpty(), DiagnosticAnchor.of(element, mirror, declaredFrom));
        return TypedValues.states(fromValues, machine);
    }

    /** Resolves the optional hook of the {@code Definition} {@code mirror} at its own declaration. */
    Optional<Binding> afterCommit(Element element, AnnotationMirror mirror, MachineTypes machine) {
        return afterCommit(element, mirror, annotations.values(mirror), Definition.AFTER_COMMIT, machine);
    }

    /** The hook that {@code hook} names, an element of {@code declared}, the values of {@code mirror}. */
    private <E extends AnnotationElement> Optional<Binding> afterCommit(Element element, AnnotationMirror mirror,
            Annotations.Values<E> declared, E hook, MachineTypes machine) {
        return single(element, mirror, declared, hook)
                .flatMap((AnnotationValue value) -> resolve(value, Bindings.Role.HOOK, element, mirror, machine));
    }

    /** The one value {@code declared} holds in {@code read}, and empty when that element holds none. */
    private <E extends AnnotationElement> Optional<AnnotationValue> single(Element element, AnnotationMirror mirror,
            Annotations.Values<E> declared, E read) {
        return TypedValues.optional(declared, read, DiagnosticAnchor.of(element, mirror, declared.value(read)),
                diagnostics);
    }

    /**
     * The guards the edge asks, in declaration order; {@code SG105} for one the declaration names twice, and for one
     * whose member has the simple name of an earlier one's: the generated guard is named by that simple name, which a
     * rejection reports, so two guards of one edge that shared it could not be told apart.
     */
    private List<Binding> guards(Element element, AnnotationMirror mirror,
            Annotations.Values<Transition> declared, MachineTypes machine) {
        List<Binding> guards = new ArrayList<>();
        Set<RenderedType> seen = new LinkedHashSet<>();
        Map<GuardName, TypeMirror> named = new HashMap<>();
        for (AnnotationValue value : declared.array(Transition.GUARDS)) {
            if (!(value.getValue() instanceof TypeMirror symbol)) {
                continue;
            }
            if (!seen.add(ManifestTypes.render(symbol))) {
                DiagnosticAnchor.of(element, mirror, value).report(diagnostics, DiagnosticCode.SG105,
                        "the guard " + symbol + " is declared twice");
                continue;
            }
            Optional<Binding> guard = resolve(value, Bindings.Role.GUARD, element, mirror, machine);
            if (guard.isEmpty()) {
                continue;
            }
            GuardName name = new GuardName(guard.get().methodName().value());
            TypeMirror earlier = named.putIfAbsent(name, symbol);
            if (earlier != null) {
                DiagnosticAnchor.of(element, mirror, value).report(diagnostics, DiagnosticCode.SG105,
                        "the guards " + earlier + " and " + symbol + " share the name " + name
                                + ", which a rejection reports: the guards of one edge need members of distinct names");
                continue;
            }
            List<AnnotationValue> propagates = propagates(guard.get());
            List<TypeMirror> types = classes(propagates);
            if (structure.checkPropagates(name, types, element, mirror, value)) {
                guards.add(guard.get().propagating(types));
            }
        }
        return guards;
    }

    /**
     * The class values of the {@code propagates} of the {@code GraphGuard} on the method {@code guard} calls, which
     * javac reads from a dependency's class file too, since the annotation's retention is CLASS; none when the marker
     * declares none.
     */
    private List<AnnotationValue> propagates(Binding guard) {
        return annotations.find(guard.method(), GraphGuard.class)
                .map((AnnotationMirror marker) -> classValues(
                        annotations.<AnnotationElement.GraphGuard>values(marker)
                                .array(AnnotationElement.GraphGuard.PROPAGATES)))
                .orElse(List.of());
    }

    /** The method {@code value} names when it is used as {@code role}, or empty after the resolver reported why. */
    private Optional<Binding> resolve(AnnotationValue value, Bindings.Role role, Element element,
            AnnotationMirror mirror, MachineTypes machine) {
        if (!(value.getValue() instanceof TypeMirror symbol)) {
            // javac has already refused a value it could not read as the symbol the element declares.
            return Optional.empty();
        }
        return symbols.resolve(symbol, role, machine, Optional.empty(), DiagnosticAnchor.of(element, mirror, value));
    }

    /** The timeout {@code value} holds, read from the nested declaration it is written as. */
    private Optional<Duration> duration(AnnotationValue value, Element element, AnnotationMirror mirror) {
        if (!(value.getValue() instanceof AnnotationMirror timeout)) {
            return Optional.empty();
        }
        return timeouts.read(timeout, DiagnosticAnchor.of(element, mirror, value));
    }

    /** The recovery rules {@code declared} holds in its {@code recoveries}, in declaration order. */
    private List<RecoveryModel> recoveries(Annotations.Values<Transition> declared, MachineTypes machine) {
        List<RecoveryModel> recoveries = new ArrayList<>();
        for (AnnotationValue value : declared.array(Transition.RECOVERIES)) {
            if (value.getValue() instanceof AnnotationMirror recovery) {
                recovery(recovery, machine).ifPresent(recoveries::add);
            }
        }
        return recoveries;
    }

    /**
     * The rule {@code recovery} declares, or empty when javac could not read its kind as a class or its transition as
     * a constant of {@code machine}'s own enum. A type of its failsOn javac could not read as a class is left out.
     */
    private Optional<RecoveryModel> recovery(AnnotationMirror recovery, MachineTypes machine) {
        Annotations.Values<Recovery> declared = annotations.values(recovery);
        Optional<AnnotationValue> declaredKind = declared.find(Recovery.KIND);
        Optional<AnnotationValue> declaredTransition = declared.find(Recovery.TRANSITION);
        if (declaredKind.isEmpty() || declaredTransition.isEmpty()
                || !(declaredKind.get().getValue() instanceof TypeMirror kind)) {
            return Optional.empty();
        }
        Optional<TransitionName> transition = TypedValues.transition(declaredTransition.get(), machine);
        List<AnnotationValue> failsOnValues = classValues(declared.array(Recovery.FAILS_ON));
        return transition.map((TransitionName identifier) -> new RecoveryModel(kind, identifier, classes(failsOnValues),
                recovery, declaredKind.get(), failsOnValues, flag(declared, Recovery.CONTINUE_CHAIN)));
    }

    /** The exception types an array element names, skipping any value javac could not read as a class. */
    private static List<TypeMirror> classes(List<AnnotationValue> values) {
        List<TypeMirror> types = new ArrayList<>();
        for (AnnotationValue value : values) {
            if (value.getValue() instanceof TypeMirror type) {
                types.add(type);
            }
        }
        return types;
    }

    /** The values of an array element that javac read as a class, in their order, skipping any other. */
    private static List<AnnotationValue> classValues(List<AnnotationValue> values) {
        List<AnnotationValue> classes = new ArrayList<>();
        for (AnnotationValue value : values) {
            if (value.getValue() instanceof TypeMirror) {
                classes.add(value);
            }
        }
        return classes;
    }

    /**
     * What the runtime names the edge's action by: the operation's own name, the selected method's for a type-level
     * edge, nothing for a move.
     */
    private static Optional<ActionName> name(Optional<Binding> action, Optional<MemberName> operation) {
        return action.map((Binding selected) ->
                new ActionName(operation.orElseGet(selected::methodName).value()));
    }
}
