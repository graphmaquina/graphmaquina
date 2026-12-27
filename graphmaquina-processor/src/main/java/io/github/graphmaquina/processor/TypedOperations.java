package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.internal.VocabularyKind;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.vocabulary.VocabularyAnnotation;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.Binding;
import io.github.graphmaquina.processor.model.ElementNames;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.OperationModel;
import io.github.graphmaquina.processor.model.TransitionModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeMirror;
import lombok.RequiredArgsConstructor;

/**
 * Reads the operations of a facade from the abstract methods it declares itself, as {@link TypedMachineModelBuilder}
 * describes them, and sets apart the methods that are a check or a choice.
 */
@RequiredArgsConstructor
final class TypedOperations {

    private final OwnVocabulary own;
    private final StructuralChecks structure;
    private final TypedTransitions transitions;
    private final TypedChecks checks;
    private final TypedChoices choices;
    private final AutomaticChecks automaticChecks;
    private final Diagnostics diagnostics;

    /**
     * The operations of the facade, each with the identifier it executes and every edge its own declarations
     * open. All of a method's annotations must name one identifier, and no two methods may own the same one. A
     * redeclaration of a method of {@code Machine} or a public method of {@code Object} is no operation, since the
     * companion writes or inherits that method already: one that carries vocabulary, or declares a result the
     * companion's method cannot return, is refused as {@code SG504}. A method that carries a {@code Check} of the
     * facade's own vocabulary and no {@code Transition} is no operation either: it is added to
     * {@code checkMethods}, for {@link TypedChecks} to read once every operation is known. One that carries both is
     * {@code SG514}, and is still read as the operation its {@code Transition} declares. Likewise a method that
     * carries a {@code Choice} and no {@code Transition} is added to {@code choiceMethods}, for {@link TypedChoices};
     * one that carries a {@code Choice} beside a {@code Transition} is {@code SG516}, and is still read as that
     * operation, and one that carries a {@code Choice} beside a {@code Check} only is {@code SG516}, and is read as
     * neither a check nor a choice.
     */
    List<OperationModel> read(TypeElement type, MachineTypes types, Optional<Binding> defaultAfterCommit,
                              List<ExecutableElement> checkMethods, List<ExecutableElement> choiceMethods) {
        List<OperationModel> operations = new ArrayList<>();
        Map<TransitionName, ExecutableElement> owners = new LinkedHashMap<>();
        for (Element member : type.getEnclosedElements()) {
            if (member.getKind() != ElementKind.METHOD) {
                continue;
            }
            ExecutableElement method = (ExecutableElement) member;
            if (!StructuralChecks.isOperation(method)) {
                continue;
            }
            List<AnnotationMirror> mirrors = own.findAll(method, VocabularyKind.TRANSITION, type);
            List<AnnotationMirror> checked = own.findAll(method, VocabularyKind.CHECK, type);
            List<AnnotationMirror> chosen = own.findAll(method, VocabularyKind.CHOICE, type);
            Optional<ExecutableElement> builtIn = structure.overriddenBuiltIn(method, type);
            if (builtIn.isPresent()) {
                structure.checkNotAnOperation(method, builtIn.get(), type,
                        !mirrors.isEmpty() || !checked.isEmpty() || !chosen.isEmpty());
                continue;
            }
            if (mirrors.isEmpty() && !(checked.isEmpty() && chosen.isEmpty())) {
                apart(method, checked, chosen, checkMethods, choiceMethods);
                continue;
            }
            if (!checked.isEmpty()) {
                checks.checkNotOnOperation(method, checked.get(0));
            }
            if (!chosen.isEmpty()) {
                choices.checkAlone(method, chosen.get(0), VocabularyAnnotation.TRANSITION);
            }
            operation(method, mirrors, types, defaultAfterCommit, owners).ifPresent(operations::add);
        }
        return operations;
    }

    /**
     * Routes {@code method}, which carries no {@code Transition} of the facade's own vocabulary but carries
     * {@code checked}, its {@code Check} annotations, or {@code chosen}, its {@code Choice} annotations: to
     * {@code checkMethods} when it carries no {@code Choice}, to {@code choiceMethods} when it carries no
     * {@code Check}, and to {@code SG516} when it carries both.
     */
    private void apart(ExecutableElement method, List<AnnotationMirror> checked, List<AnnotationMirror> chosen,
            List<ExecutableElement> checkMethods, List<ExecutableElement> choiceMethods) {
        if (chosen.isEmpty()) {
            checkMethods.add(method);
        } else if (checked.isEmpty()) {
            choiceMethods.add(method);
        } else {
            choices.checkAlone(method, chosen.get(0), VocabularyAnnotation.CHECK);
        }
    }

    /**
     * The operation {@code method} declares with {@code mirrors}, the {@code Transition} annotations of its own
     * vocabulary it carries, or empty when it has a problem, which was reported. {@code owners} holds the method that
     * owns each identifier claimed so far.
     */
    private Optional<OperationModel> operation(ExecutableElement method, List<AnnotationMirror> mirrors,
            MachineTypes types, Optional<Binding> defaultAfterCommit,
            Map<TransitionName, ExecutableElement> owners) {
        if (!structure.checkOperationDeclared(method, !mirrors.isEmpty())
                || !structure.checkOperationSignature(method, types)) {
            return Optional.empty();
        }
        Optional<TransitionName> identifier = identity(method, mirrors, types);
        if (identifier.isEmpty() || !owns(method, identifier.get(), owners)) {
            return Optional.empty();
        }
        MemberName name = ElementNames.member(method);
        Optional<VariableElement> input = method.getParameters().size() == 2
                ? Optional.of(method.getParameters().get(1)) : Optional.empty();
        Optional<TypeMirror> inputType = input.map(VariableElement::asType);
        List<TransitionModel> edges = new ArrayList<>();
        for (AnnotationMirror mirror : mirrors) {
            transitions.read(method, mirror, types, Optional.of(name), defaultAfterCommit).ifPresent(edges::add);
        }
        if (edges.size() != mirrors.size() || !runsItsEdges(method, identifier.get(), edges)) {
            return Optional.empty();
        }
        automaticChecks.checkOperationInput(method, input, mirrors, edges);
        return Optional.of(new OperationModel(name, identifier.get(), edges, inputType,
                ElementNames.parameter(method.getParameters().get(0)), input.map(ElementNames::parameter)));
    }

    /**
     * Whether no edge {@code method} declares for {@code identifier} is a gate or external, which no operation runs:
     * {@code SG517} at the method otherwise.
     */
    private boolean runsItsEdges(ExecutableElement method, TransitionName identifier, List<TransitionModel> edges) {
        if (TypedChecks.marked(edges, identifier, TransitionModel::gate)) {
            diagnostics.error(DiagnosticCode.SG517, method.getSimpleName() + " executes " + identifier + ", which is a"
                    + " gate: no operation runs a gate; declare it on the facade and ask it with a Check", method);
            return false;
        }
        if (TypedChecks.marked(edges, identifier, TransitionModel::external)) {
            diagnostics.error(DiagnosticCode.SG517, method.getSimpleName() + " executes " + identifier + ", which is"
                    + " external: another system takes it, so no operation runs it; declare it on the facade", method);
            return false;
        }
        return true;
    }

    /**
     * The one identifier every annotation of {@code method} names, or empty after {@code SG703} when they
     * disagree. The identity of an operation is what it executes, never the name of its action or of the
     * method itself.
     */
    private Optional<TransitionName> identity(ExecutableElement method, List<AnnotationMirror> mirrors,
            MachineTypes types) {
        Set<TransitionName> identifiers = new LinkedHashSet<>();
        for (AnnotationMirror mirror : mirrors) {
            transitions.identifier(mirror, types).ifPresent(identifiers::add);
        }
        if (identifiers.isEmpty()) {
            // javac has already refused an id it could not read as a constant of this machine's own enum.
            return Optional.empty();
        }
        if (identifiers.size() > 1) {
            diagnostics.error(DiagnosticCode.SG703, method.getSimpleName() + " declares the transitions " + identifiers
                    + ": every annotation of one operation names the same identifier", method);
            return Optional.empty();
        }
        return Optional.of(identifiers.iterator().next());
    }

    /** SG703 unless {@code identifier} is still unclaimed: two methods cannot execute the same transition. */
    private boolean owns(ExecutableElement method, TransitionName identifier,
            Map<TransitionName, ExecutableElement> owners) {
        ExecutableElement previous = owners.putIfAbsent(identifier, method);
        if (previous == null) {
            return true;
        }
        diagnostics.error(DiagnosticCode.SG703, "the transition " + identifier + " is already executed by "
                + previous.getSimpleName() + ": one identifier belongs to one operation", method);
        return false;
    }
}
