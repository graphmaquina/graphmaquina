package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.internal.VocabularyKind;
import io.github.graphmaquina.api.ChoiceEligibility;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Choice;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Transition;
import io.github.graphmaquina.codegen.vocabulary.VocabularyAnnotation;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.internal.EdgeTexts;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.ChoiceModel;
import io.github.graphmaquina.processor.model.ElementNames;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.OperationModel;
import io.github.graphmaquina.processor.model.SubmachineModel;
import io.github.graphmaquina.processor.model.TransitionModel;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeMirror;

/**
 * Reads the choices a facade declares: its abstract methods that carry the {@code Choice} generated for that very
 * machine and neither a {@code Transition} nor a {@code Check}, each of which runs, or checks without running it, the
 * first of the candidate identifiers it names that is admitted.
 *
 * <p>A choice is no operation. It owns no identifier, so a candidate may also have an operation of its own, and opens
 * no edge. Its result says what it does: {@code Outcome<E, S, T>} runs the choice and
 * {@code ChoiceEligibility<E, S, T>} checks it, over the parameters {@code (E)} or {@code (E, I)}, without varargs
 * or type parameters of its own. It names at least one candidate, and each once. Each candidate is declared by an
 * edge of the graph and is no exit of a sub-machine, which only the sub-machine runs, and one that an operation of
 * the facade executes needs the input of that operation: of the same type, and none when the operation takes none.
 * An identifier that failure routes use may be a candidate, since a call can still request it. Each of these rules is
 * {@code SG516}, with a message of its own, and so is a method that carries a {@code Choice} beside a
 * {@code Transition} or a {@code Check}, since a choice is declared on a method of its own. An external identifier,
 * which another system takes, is no candidate of any choice, and a gate, which only a check asks, is a candidate only
 * of a choice that checks ({@code SG517}).</p>
 *
 * <p>A candidate that no edge declares, but whose {@code Transition} the facade or one of its methods carries, belongs
 * to a declaration refused for a reason already reported, and draws nothing more; the choice is left out. Where a
 * {@code Choice} may be written at all is asked elsewhere: on a default, static or private method it is never read,
 * which {@link VocabularyPlacement} reports, and the {@code Choice} of another machine is refused where it is read,
 * by the builder of the facade that carries it.</p>
 */
final class TypedChoices {

    /** What the method of a choice does, as its result says, or that its result is neither of the two. */
    private enum Role {
        /** It returns {@code Outcome<E, S, T>}: it runs the choice. */
        RUNS,
        /** It returns {@code ChoiceEligibility<E, S, T>}: it checks the choice without running it. */
        CHECKS,
        /** It returns anything else, which SG516 reported. */
        REFUSED
    }

    private final TypedChecks checks;
    private final Signatures signatures;
    private final Diagnostics diagnostics;
    private final Annotations annotations;

    TypedChoices(TypedChecks checks, Signatures signatures, Diagnostics diagnostics) {
        this.checks = checks;
        this.signatures = signatures;
        this.diagnostics = diagnostics;
        this.annotations = new Annotations(signatures.elements());
    }

    /**
     * The facade, the types of its machine, the identifiers its edges declare, its operations, its sub-machines and the
     * edges it declares itself, among which are its gates and external edges: what the candidates of a choice are read
     * against.
     */
    private record Graph(TypeElement facade, MachineTypes types, Set<TransitionName> declared,
                         List<OperationModel> operations, List<SubmachineModel> submachines,
                         List<TransitionModel> edges) { }

    /**
     * The choices of {@code facade}, in the order {@code declared} holds them. {@code declared} are the abstract
     * methods the facade declares that carry a {@code Choice} of its own vocabulary and neither a {@code Transition}
     * nor a {@code Check}; {@code edges} are the edges the facade declares itself, {@code operations} its operations
     * and {@code submachines} its sub-machines, all read from the same facade. A choice with a problem is reported and
     * left out; one whose candidates javac could not read is left out, since javac has refused it already.
     */
    List<ChoiceModel> read(TypeElement facade, MachineTypes types, List<ExecutableElement> declared,
            List<TransitionModel> edges, List<OperationModel> operations, List<SubmachineModel> submachines) {
        Set<TransitionName> identifiers = new LinkedHashSet<>();
        for (TransitionModel edge : edges) {
            identifiers.add(edge.transitionId());
        }
        for (OperationModel operation : operations) {
            operation.transitions().forEach((TransitionModel edge) -> identifiers.add(edge.transitionId()));
        }
        Graph graph = new Graph(facade, types, identifiers, operations, submachines, edges);
        List<ChoiceModel> choices = new ArrayList<>();
        for (ExecutableElement method : declared) {
            Optional<AnnotationMirror> choice = checks.own(method, VocabularyKind.CHOICE, facade).stream().findFirst();
            Optional<Annotations.Values<Choice>> written = choice.map(annotations::values);
            if (written.isEmpty() || written.get().find(Choice.VALUE).isEmpty()) {
                // javac refuses a Choice that omits its candidates, and leaves them out.
                continue;
            }
            List<AnnotationValue> values = written.get().array(Choice.VALUE);
            Optional<List<TransitionName>> candidates = TypedValues.transitions(values, types);
            if (candidates.isEmpty()) {
                // javac has already refused a candidate it could not read as a constant of this machine's own enum.
                continue;
            }
            Role role = role(method, types);
            boolean shaped = shaped(method, types);
            if (role != Role.REFUSED && shaped
                    && admits(method, choice.get(), values, candidates.get(), graph, role == Role.CHECKS)) {
                choices.add(model(method, candidates.get(), role == Role.CHECKS));
            }
        }
        return choices;
    }

    /**
     * SG516 at {@code choice}, a {@code Choice} that {@code method} carries beside a vocabulary of another role,
     * {@code other}, a {@code Transition} or a {@code Check}: a choice is declared on a method of its own.
     */
    void checkAlone(ExecutableElement method, AnnotationMirror choice, VocabularyAnnotation other) {
        DiagnosticAnchor.of(method, choice).report(diagnostics, DiagnosticCode.SG516, method.getSimpleName()
                + " carries a Choice and a " + other.simpleName() + ": a Choice is declared on a method of its own,"
                + " without a Transition or a Check");
    }

    /**
     * What {@code method} does with its choice, as its result says: {@link Role#REFUSED} after SG516 when the result
     * is neither {@code Outcome<E, S, T>} nor {@code ChoiceEligibility<E, S, T>} of the machine's own types, as javac
     * resolved them.
     */
    private Role role(ExecutableElement method, MachineTypes types) {
        TypeMirror result = method.getReturnType();
        if (signatures.same(result, signatures.declared(Outcome.class, types.entity(), types.states(),
                types.transitions()))) {
            return Role.RUNS;
        }
        if (signatures.same(result, signatures.declared(ChoiceEligibility.class, types.entity(), types.states(),
                types.transitions()))) {
            return Role.CHECKS;
        }
        String arguments = "<" + types.entityName() + ", " + types.statesName() + ", " + types.transitionsName() + ">";
        diagnostics.error(DiagnosticCode.SG516, method.getSimpleName() + " must return Outcome" + arguments
                + ", to run the choice, or ChoiceEligibility" + arguments + ", to check it", method);
        return Role.REFUSED;
    }

    /**
     * SG516 unless {@code method} takes the entity, and at most one input after it, without varargs or type
     * parameters of its own.
     */
    private boolean shaped(ExecutableElement method, MachineTypes types) {
        List<? extends VariableElement> parameters = method.getParameters();
        if ((parameters.size() == 1 || parameters.size() == 2) && !method.isVarArgs()
                && method.getTypeParameters().isEmpty()
                && signatures.same(parameters.get(0).asType(), types.entity())) {
            return true;
        }
        MemberName name = ElementNames.member(method);
        diagnostics.error(DiagnosticCode.SG516, name + " must be declared as " + name + "(" + types.entityName()
                + ") or " + name + "(" + types.entityName() + ", I), the entity and at most one input, without"
                + " varargs or method type parameters", method);
        return false;
    }

    /**
     * Whether every candidate of {@code choice}, the {@code Choice} of {@code method}, may be one: SG516 at the
     * choice when it names none, SG517 at the value of each candidate {@link #misuse} refuses, and SG516 at the value
     * of each other one {@link #refusal} refuses. A candidate whose own declaration was refused, as {@link #reported}
     * says, is no candidate, and draws nothing more. {@code check} is whether the choice checks rather than runs.
     */
    private boolean admits(ExecutableElement method, AnnotationMirror choice, List<AnnotationValue> values,
            List<TransitionName> candidates, Graph graph, boolean check) {
        MemberName name = ElementNames.member(method);
        if (candidates.isEmpty()) {
            DiagnosticAnchor.of(method, choice).report(diagnostics, DiagnosticCode.SG516,
                    name + " names no candidate: a Choice names at least one identifier");
            return false;
        }
        Optional<TypeMirror> input = method.getParameters().size() == 2
                ? Optional.of(method.getParameters().get(1).asType()) : Optional.empty();
        Set<TransitionName> named = new LinkedHashSet<>();
        boolean admitted = true;
        for (int index = 0; index < candidates.size(); index++) {
            TransitionName candidate = candidates.get(index);
            boolean first = named.add(candidate);
            if (first && reported(candidate, graph)) {
                admitted = false;
                continue;
            }
            Optional<String> misuse = first ? misuse(candidate, check, graph) : Optional.empty();
            if (misuse.isPresent()) {
                DiagnosticAnchor.of(method, choice, values.get(index)).report(diagnostics, DiagnosticCode.SG517,
                        name + " names " + candidate + misuse.get());
                admitted = false;
                continue;
            }
            Optional<String> refusal = first
                    ? refusal(name, candidate, input, graph)
                    : Optional.of(" twice: a Choice names each candidate once");
            if (refusal.isPresent()) {
                DiagnosticAnchor.of(method, choice, values.get(index)).report(diagnostics, DiagnosticCode.SG516,
                        name + " names " + candidate + refusal.get());
            }
            admitted &= refusal.isEmpty();
        }
        return admitted;
    }

    /**
     * Whether no edge of {@code graph} declares {@code candidate} because its own declaration was refused, which was
     * reported: the facade or one of its methods carries its {@code Transition}, as {@link #refused} says.
     */
    private boolean reported(TransitionName candidate, Graph graph) {
        return !graph.declared().contains(candidate) && refused(candidate, graph);
    }

    /**
     * Why {@code candidate} cannot be a candidate of a choice that checks, when {@code check}, or runs: an external
     * identifier never, a gate only of a choice that checks; said after the candidate's name, and empty when it can be.
     */
    private static Optional<String> misuse(TransitionName candidate, boolean check, Graph graph) {
        if (TypedChecks.marked(graph.edges(), candidate, TransitionModel::external)) {
            return Optional.of(", which is external: another system takes it, so no Choice names it");
        }
        if (!check && TypedChecks.marked(graph.edges(), candidate, TransitionModel::gate)) {
            return Optional.of(", which is a gate: only a check asks a gate, so a Choice that runs names none; return"
                    + " ChoiceEligibility to check it");
        }
        return Optional.empty();
    }

    /**
     * Why {@code candidate}, named once by the choice {@code name}, whose input is {@code input}, cannot be one of its
     * candidates, said after the candidate's name; empty when it can be. Only for a candidate that
     * {@link #reported} does not leave out.
     */
    private Optional<String> refusal(MemberName name, TransitionName candidate, Optional<TypeMirror> input,
            Graph graph) {
        if (!graph.declared().contains(candidate)) {
            return Optional.of(", which no edge of " + graph.facade().getSimpleName() + " declares: each candidate of a"
                    + " Choice is the identifier of an edge");
        }
        for (SubmachineModel submachine : graph.submachines()) {
            for (SubmachineModel.Exit exit : submachine.exits()) {
                if (exit.transition().equals(candidate)) {
                    return Optional.of(", an exit of the sub-machine of "
                            + EdgeTexts.describeState(ElementNames.machine(graph.facade()), submachine.state())
                            + ", which only the sub-machine runs: a Choice cannot name an exit");
                }
            }
        }
        for (OperationModel operation : graph.operations()) {
            if (operation.transitionId().equals(candidate) && !sameInput(operation.inputType(), input)) {
                return Optional.of(", which " + operation.name() + " executes with " + described(operation.inputType())
                        + ", while " + name + " takes " + described(input) + ": a Choice takes the same input as each"
                        + " operation that executes one of its candidates");
            }
        }
        return Optional.empty();
    }

    /**
     * Whether the facade of {@code graph}, or one of its methods whatever its modifiers, carries a {@code Transition}
     * of its own vocabulary that names {@code candidate}, which no edge declares: a declaration refused, as
     * {@code SG504}, {@code SG703} or an error of the edge, which was reported.
     */
    private boolean refused(TransitionName candidate, Graph graph) {
        if (checks.declaredOnAMethod(graph.facade(), candidate, graph.types())) {
            return true;
        }
        for (AnnotationMirror transition : checks.own(graph.facade(), VocabularyKind.TRANSITION, graph.facade())) {
            Optional<TransitionName> named = annotations.<Transition>values(transition)
                    .find(Transition.ID)
                    .flatMap((AnnotationValue value) -> TypedValues.transition(value, graph.types()));
            if (named.isPresent() && named.get().equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code operation} and {@code choice} both take no input, or inputs of the same type. */
    private boolean sameInput(Optional<TypeMirror> operation, Optional<TypeMirror> choice) {
        return operation.isPresent() == choice.isPresent()
                && operation.map((TypeMirror type) -> signatures.same(type, choice.get())).orElse(true);
    }

    /** {@code an input of type I}, or {@code no input}. */
    private static String described(Optional<TypeMirror> input) {
        return input.map((TypeMirror type) -> "an input of type " + type).orElse("no input");
    }

    /** The choice {@code method} declares of {@code candidates}, a check when {@code check} is true. */
    private static ChoiceModel model(ExecutableElement method, List<TransitionName> candidates, boolean check) {
        Optional<VariableElement> input = method.getParameters().size() == 2
                ? Optional.of(method.getParameters().get(1)) : Optional.empty();
        return new ChoiceModel(ElementNames.member(method), candidates, check,
                ElementNames.parameter(method.getParameters().get(0)), input.map(ElementNames::parameter),
                input.map(VariableElement::asType));
    }
}
