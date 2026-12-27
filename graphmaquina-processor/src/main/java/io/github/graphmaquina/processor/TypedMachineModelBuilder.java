package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.internal.VocabularyKind;
import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Definition;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.dsl.EdgeKey;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.processor.model.AutomaticOrderModel;
import io.github.graphmaquina.processor.model.Binding;
import io.github.graphmaquina.processor.model.CheckModel;
import io.github.graphmaquina.processor.model.ChoiceModel;
import io.github.graphmaquina.processor.model.ElementNames;
import io.github.graphmaquina.processor.model.MachineModel;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.OperationModel;
import io.github.graphmaquina.processor.model.Property;
import io.github.graphmaquina.processor.model.RejectionModel;
import io.github.graphmaquina.processor.model.StateAccess;
import io.github.graphmaquina.processor.model.StatePolicyModel;
import io.github.graphmaquina.processor.model.SubmachineModel;
import io.github.graphmaquina.processor.model.TransitionModel;
import io.github.graphmaquina.processor.model.WatchModel;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeMirror;

/**
 * Turns a machine that declares its graph with the vocabulary generated for it into the {@link MachineModel}
 * the generators read, reporting every problem it finds with an SG code.
 *
 * <p>A facade is told what shape it must take, a top-level interface over a concrete entity and two distinct enums,
 * which no {@code Definition} can make of it, before it is told to apply its {@code Definition}. Identity comes first
 * among its declarations, twice over. The facade must carry the {@code Definition} generated for that very machine,
 * and every other declaration on it must belong to the same vocabulary, so a machine can never be described with the
 * annotations of another one that happens to have the same states. Inside the machine, an edge is identified by its
 * own {@code id}: one method owns one identifier and every annotation it carries must agree on it, while the interface
 * may add further branches of that identifier from other origins. Each state and each identifier is read as the enum
 * constant it is, checked against the machine's own enum, and only then named; each symbol is resolved to the
 * exported member behind it. What the language itself refuses — a constant of another enum, an annotation that omits
 * an element it requires — is left to javac, which has already reported it precisely.</p>
 *
 * <p>Everything the model must hold beyond that is a rule about a graph and not about a declaration, so it is
 * asked of {@link StructuralChecks}: the signature of an operation and the full outline of the graph. A key two
 * edges claim is reported here instead, and a state given two policies, a rejection declared twice and a blank reason
 * by {@link TypedPolicies}, as {@code SG102} and {@code SG103}, the codes the outline check gives a duplicate and a
 * blank reason.</p>
 *
 * <p>Only what the companion can implement is accepted. The operations, the checks and the choices are read from the
 * abstract methods the facade declares itself, so an abstract method it inherits from another interface than
 * {@code Machine} is refused as {@code SG504}, except a redeclaration of a method of {@code Machine} or a public method
 * of {@code Object} that the method the companion writes or inherits for it implements; one whose result that method
 * cannot return is refused with that reason. A method the facade declares that overrides one of those is no operation,
 * and is refused as {@code SG504} when it carries vocabulary or declares a result the companion's method cannot return.
 * So is an instance method the facade declares or inherits that has the signature of the companion's static
 * {@code graph(...)}, which only a model whose bindings all resolved tells, and only when no vocabulary of the machine
 * is missing from it. An abstract method the facade declares that carries a {@code Check} of its own vocabulary and no
 * {@code Transition} is no operation either, but a check, which {@link TypedChecks} reads against the operations once
 * they are all known, and one that carries a {@code Choice} and no {@code Transition} is a choice, which
 * {@link TypedChoices} reads once the operations and the sub-machines are known; one that carries a {@code Choice} and
 * a {@code Check} is neither. An entity of a parameterized type, which generated code can only name by its class, is
 * refused as {@code SG601}. A gate or an external edge is declared on the facade itself: an operation that declares
 * one is refused as {@code SG517}.</p>
 */
final class TypedMachineModelBuilder {

    private final StructuralChecks structure;
    private final PropertyResolver properties;
    private final TypedTransitions transitions;
    private final TypedPairs pairs;
    private final OwnVocabulary own;
    private final TypedOperations operations;
    private final TypedWatchReader watches;
    private final TypedSubmachineReader submachines;
    private final Signatures signatures;
    private final Diagnostics diagnostics;
    private final Annotations annotations;
    private final TypedChecks checks;
    private final TypedChoices choices;
    private final TypedPolicies policies;
    private final AutomaticChecks automaticChecks;

    TypedMachineModelBuilder(VocabularyRegistry vocabulary, StructuralChecks structure, PropertyResolver properties,
            TypedTransitions transitions, TypedPairs pairs, TypedWatchReader watches, TypedSubmachineReader submachines,
            Signatures signatures, AutomaticChecks automaticChecks, Diagnostics diagnostics) {
        this.structure = structure;
        this.properties = properties;
        this.transitions = transitions;
        this.pairs = pairs;
        this.watches = watches;
        this.submachines = submachines;
        this.signatures = signatures;
        this.automaticChecks = automaticChecks;
        this.diagnostics = diagnostics;
        this.annotations = new Annotations(signatures.elements());
        this.checks = new TypedChecks(vocabulary, signatures, diagnostics);
        this.choices = new TypedChoices(checks, signatures, diagnostics);
        this.policies = new TypedPolicies(annotations, diagnostics);
        this.own = new OwnVocabulary(vocabulary, pairs, annotations, diagnostics);
        this.operations = new TypedOperations(own, structure, transitions, checks, choices, automaticChecks,
                diagnostics);
    }

    /**
     * Empty when the machine has an error this processor reports, or a value javac refused that the model cannot do
     * without; nothing is generated for it then. {@code complete} is false when part of the machine's vocabulary is
     * written where no builder reads it, or on the facade of another machine, whose builder refuses it, or when a
     * declaration holds a value javac could not resolve: every declaration is still checked, but no conclusion is
     * drawn from the graph as a whole, nor from the classes it binds, since that graph misses what the author
     * declared.
     */
    Optional<MachineModel> build(TypeElement type, boolean complete) {
        int before = diagnostics.errors();
        List<AnnotationMirror> definitions = own.findAll(type, VocabularyKind.DEFINITION, type);
        DiagnosticAnchor header = definitions.isEmpty()
                ? DiagnosticAnchor.of(type)
                : DiagnosticAnchor.of(type, definitions.get(0));
        Optional<MachineTypes> types = facadeTypes(type, header);
        if (types.isEmpty()) {
            return Optional.empty();
        }
        if (definitions.isEmpty()) {
            diagnostics.error(DiagnosticCode.SG502,
                    type.getSimpleName() + " declares no graph: apply the Definition generated for it"
                    + ", which is the vocabulary its own name, states and transitions belong to", type);
            return Optional.empty();
        }
        Optional<MachineModel> model = model(type, types.get(), definitions.get(0), before);
        if (model.isEmpty()) {
            return Optional.empty();
        }
        if (complete) {
            structure.checkOutline(model.get(), header);
            structure.checkGraphFactory(model.get());
        }
        return diagnostics.errors() > before ? Optional.empty() : model;
    }

    /**
     * The entity, state and transition types of the facade {@code type}, or empty after {@code SG502} or
     * {@code SG601} at {@code header} when it is no top-level interface extending {@code Machine<E, S, T>} over a
     * concrete entity type that is not parameterized and two distinct enum types.
     */
    private Optional<MachineTypes> facadeTypes(TypeElement type, DiagnosticAnchor header) {
        if (!structure.checkTopLevel(type, header)) {
            return Optional.empty();
        }
        Optional<MachineTypes> resolved = structure.machineTypes(type);
        if (resolved.isEmpty()) {
            // An invalid declaration is SG502; a declaration whose E, S and T do not resolve is SG601.
            if (type.getKind() != ElementKind.INTERFACE) {
                header.report(diagnostics, DiagnosticCode.SG502,
                        type.getSimpleName() + " must be an interface extending"
                        + " Machine<E, S, T>");
            } else {
                header.report(diagnostics, DiagnosticCode.SG601,
                        type.getSimpleName() + " does not resolve Machine<E, S, T>"
                        + " to a concrete entity type and two distinct enum types for its states and its"
                        + " transition identifiers");
            }
            return Optional.empty();
        }
        MachineTypes types = resolved.get();
        if (StructuralChecks.hasParameterizedEntity(types)) {
            header.report(diagnostics, DiagnosticCode.SG601,
                    type.getSimpleName() + " declares its entity as " + types.entity()
                    + ", a parameterized type: generated code names the entity by its class, so the entity type must"
                    + " not be parameterized");
            return Optional.empty();
        }
        return resolved;
    }

    /**
     * The model that {@code definition}, the {@code Definition} the facade {@code type} carries, and the other
     * declarations of the facade describe, each of them checked. Empty when javac refused a value of the
     * {@code Definition} the model needs, when its state or identity property did not resolve, or when an error was
     * reported since the build of the machine started, with {@code before} errors.
     */
    private Optional<MachineModel> model(TypeElement type, MachineTypes types, AnnotationMirror definition,
                                         int before) {
        Optional<AnnotationValue> declaredInitial = annotations.find(definition, Definition.INITIAL);
        Optional<AnnotationValue> declaredState = annotations.find(definition, Definition.STATE);
        Optional<AnnotationValue> declaredId = annotations.find(definition, Definition.ID);
        if (declaredInitial.isEmpty() || declaredState.isEmpty() || declaredId.isEmpty()) {
            // javac refuses a Definition that omits an element it requires, and leaves that element out.
            return Optional.empty();
        }
        Optional<StateName> initial = TypedValues.state(declaredInitial.get(), types);
        Optional<List<StateName>> terminals = TypedValues.states(
                annotations.array(definition, Definition.TERMINALS), types);
        Optional<List<StateName>> cycleAllowed = TypedValues.states(
                annotations.array(definition, Definition.ALLOWS_CYCLE), types);
        if (initial.isEmpty() || terminals.isEmpty() || cycleAllowed.isEmpty()) {
            return Optional.empty();
        }
        Optional<StateAccess> state = TypedValues.symbol(declaredState.get()).flatMap((TypeMirror symbol) ->
                properties.state(symbol, types, DiagnosticAnchor.of(type, definition, declaredState.get())));
        Optional<Property> id = TypedValues.symbol(declaredId.get()).flatMap((TypeMirror symbol) ->
                properties.id(symbol, types, DiagnosticAnchor.of(type, definition, declaredId.get())));
        Optional<Binding> defaultAfterCommit = transitions.afterCommit(type, definition, types);

        List<StatePolicyModel> statePolicies = policies.policies(type,
                own.findAll(type, VocabularyKind.STATE_POLICY, type), types);
        List<RejectionModel> rejections = policies.rejections(type,
                own.findAll(type, VocabularyKind.REJECT, type), types);
        List<TransitionModel> declared = declared(type, types, defaultAfterCommit);
        List<ExecutableElement> checkMethods = new ArrayList<>();
        List<ExecutableElement> choiceMethods = new ArrayList<>();
        List<OperationModel> executed = operations.read(type, types, defaultAfterCommit, checkMethods,
                choiceMethods);
        List<CheckModel> declaredChecks = checks.read(type, types, checkMethods, executed, declared);
        automaticChecks.checkTypeLevelInput(type, declared, executed);
        List<AutomaticOrderModel> orders = policies.automaticOrders(
                own.findAll(type, VocabularyKind.AUTOMATIC_ORDER, type), types);
        structure.checkInheritedOperations(type);
        List<WatchModel> watched = new ArrayList<>();
        List<SubmachineModel> bound = paired(type, types, executed, watched);
        List<ChoiceModel> declaredChoices = choices.read(type, types, choiceMethods, declared, executed, bound);
        checkDuplicateKeys(type, declared, executed);
        return state.isEmpty() || id.isEmpty() || diagnostics.errors() > before
                ? Optional.empty()
                : Optional.of(new MachineModel(types, ElementNames.packageOf(type), initial.get(), terminals.get(),
                        cycleAllowed.get(), state.get().reader(), state.get().writer(), id.get(), statePolicies,
                        rejections, declared, executed, watched, bound, declaredChecks, declaredChoices, orders,
                        automaticChain(definition)));
    }

    /**
     * The sub-machines the facade {@code type} binds and, added to {@code watched}, the watches it declares, both read
     * from the vocabulary of its pairs, then {@code SG608} for every peer it declares and uses for neither.
     * {@code operations} are its operations, none of which may execute an exit.
     */
    private List<SubmachineModel> paired(TypeElement type, MachineTypes types, List<OperationModel> operations,
            List<WatchModel> watched) {
        TypedPairs.Peers peers = pairs.peers(type);
        Set<TypeName> used = new LinkedHashSet<>();
        List<SubmachineModel> bound = submachines.read(type, types, peers, used, operations);
        watched.addAll(watches.read(type, types, peers, used));
        pairs.checkUsed(type, peers, used);
        return bound;
    }

    /**
     * The chain {@code definition} declares, and the default when javac could not read the value, which it has already
     * reported.
     */
    private AutomaticChain automaticChain(AnnotationMirror definition) {
        return annotations.find(definition, Definition.AUTOMATIC_CHAIN)
                .filter((AnnotationValue value) -> value.getValue() instanceof VariableElement)
                .map((AnnotationValue value) ->
                        AutomaticChain.valueOf(TypedValues.enumConstant(value).getSimpleName().toString()))
                .orElse(AutomaticChain.AFTER_COMMIT);
    }

    /**
     * The edges the interface declares itself rather than on an operation; one of them may be a further branch, from
     * another origin, of an identifier an operation executes.
     */
    private List<TransitionModel> declared(TypeElement type, MachineTypes types, Optional<Binding> defaultAfterCommit) {
        List<TransitionModel> declared = new ArrayList<>();
        for (AnnotationMirror transition : own.findAll(type, VocabularyKind.TRANSITION, type)) {
            transitions.read(type, transition, types, Optional.empty(), defaultAfterCommit).ifPresent(declared::add);
        }
        return declared;
    }

    /** SG102 for every {@link EdgeKey} two declarations of the same machine both claim. */
    private void checkDuplicateKeys(TypeElement type, List<TransitionModel> declared, List<OperationModel> operations) {
        List<TransitionModel> all = new ArrayList<>(declared);
        for (OperationModel operation : operations) {
            all.addAll(operation.transitions());
        }
        Set<EdgeKey> seen = new LinkedHashSet<>();
        for (TransitionModel transition : all) {
            for (StateName from : transition.from()) {
                if (!seen.add(new EdgeKey(from, transition.transitionId()))) {
                    diagnostics.error(DiagnosticCode.SG102, "the transition " + transition.transitionId() + " leaves "
                            + from + " twice", type);
                }
            }
        }
    }
}
