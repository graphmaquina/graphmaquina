package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.internal.GeneratedVocabulary;
import io.github.graphmaquina.annotation.internal.VocabularyKind;
import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Check;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Transition;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.CheckModel;
import io.github.graphmaquina.processor.model.ElementNames;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.OperationModel;
import io.github.graphmaquina.processor.model.TransitionModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;

/**
 * Reads the checks a facade declares: its abstract methods that carry the {@code Check} generated for that very
 * machine and neither a {@code Transition} nor a {@code Choice}, each of which asks whether one operation of the
 * facade may pass its admission conditions now, without running it.
 *
 * <p>A check is no operation. It owns no identifier, so it never takes part in {@code SG703}, and opens no edge, so
 * it never takes part in {@code SG804} either. Its {@code id} names the identifier one of the facade's operations
 * executes, or a gate the facade declares on itself, never another route the facade only declares on itself, the exit
 * of a sub-machine or an identifier without an edge ({@code SG512}), nor an external edge, which another system takes
 * ({@code SG517}). A check of an identifier that a method of the facade declares a {@code Transition} for, but that
 * no operation executes because that method was refused for a reason already reported, is left out without a word. A
 * check repeats the parameters of its operation, the same entity and the same input, present exactly when the
 * operation takes one, under the result {@code Eligibility<E, S, T>} of the machine's own types and without varargs
 * or type parameters of its own ({@code SG513}); the check of a gate, which has no operation, takes the entity and at
 * most one input of any type, for the gate's guards to read. An operation or a gate has one check at most, and a
 * method that carries a {@code Transition} and a {@code Check} is refused, since a check is declared on a method of
 * its own ({@code SG514}).</p>
 *
 * <p>Where a {@code Check} may be written at all is asked elsewhere: on a default, static or private method it is
 * never read, which {@link VocabularyPlacement} reports, and the {@code Check} of another machine is refused where it
 * is read, by the builder of the facade that carries it.</p>
 */
final class TypedChecks {

    private final VocabularyRegistry vocabulary;
    private final Signatures signatures;
    private final Diagnostics diagnostics;
    private final Annotations annotations;

    TypedChecks(VocabularyRegistry vocabulary, Signatures signatures, Diagnostics diagnostics) {
        this.vocabulary = vocabulary;
        this.signatures = signatures;
        this.diagnostics = diagnostics;
        this.annotations = new Annotations(signatures.elements());
    }

    /**
     * The checks of {@code facade}, in the order {@code declared} holds them. {@code declared} are the abstract
     * methods the facade declares that carry a {@code Check} of its own vocabulary and neither a {@code Transition}
     * nor a {@code Choice}, {@code operations} the operations read from the same facade and {@code edges} the edges it
     * declares itself, among which are its gates and external edges. A check with a problem is reported and left out;
     * one whose {@code id} javac could not read is left out, since javac has refused it already, and so is one whose
     * operation was refused: a method of the facade declares a {@code Transition} of that identifier, and the error
     * that refused it was reported already.
     */
    List<CheckModel> read(TypeElement facade, MachineTypes types, List<ExecutableElement> declared,
            List<OperationModel> operations, List<TransitionModel> edges) {
        List<CheckModel> checks = new ArrayList<>();
        Map<TransitionName, ExecutableElement> checked = new LinkedHashMap<>();
        for (ExecutableElement method : declared) {
            Optional<AnnotationMirror> check = own(method, VocabularyKind.CHECK, facade).stream().findFirst();
            Optional<AnnotationValue> id = check.flatMap((AnnotationMirror mirror) ->
                    annotations.find(mirror, Check.ID));
            Optional<TransitionName> identifier = id.flatMap((AnnotationValue value) ->
                    TypedValues.transition(value, types));
            if (identifier.isEmpty()) {
                // javac has already refused an id it could not read as a constant of this machine's own enum.
                continue;
            }
            Optional<OperationModel> operation = operations.stream()
                    .filter((OperationModel candidate) -> candidate.transitionId().equals(identifier.get()))
                    .findFirst();
            if (operation.isEmpty() && marked(edges, identifier.get(), TransitionModel::external)) {
                DiagnosticAnchor.of(method, check.get(), id.get()).report(diagnostics, DiagnosticCode.SG517,
                        method.getSimpleName() + " checks " + identifier.get() + ", which is external: another system"
                                + " takes it, so no Check asks it");
                continue;
            }
            if (operation.isEmpty() && marked(edges, identifier.get(), TransitionModel::gate)) {
                if (claims(method, check.get(), identifier.get(), checked) && gateShaped(method, types)) {
                    checks.add(model(method, identifier.get(), true));
                }
                continue;
            }
            if (operation.isEmpty()) {
                // Silent when a method declares the identifier: its refusal as an operation was reported already.
                if (!declaredOnAMethod(facade, identifier.get(), types)) {
                    DiagnosticAnchor.of(method, check.get(), id.get()).report(diagnostics, DiagnosticCode.SG512,
                            method.getSimpleName() + " checks " + identifier.get() + ", which no operation of "
                                    + facade.getSimpleName() + " executes: a Check names the identifier of one of"
                                    + " the facade's operations, or a gate");
                }
                continue;
            }
            if (claims(method, check.get(), identifier.get(), checked) && repeats(method, operation.get(), types)) {
                checks.add(model(method, identifier.get(), false));
            }
        }
        return checks;
    }

    /**
     * SG514 at {@code check}, a {@code Check} that {@code method} carries beside a {@code Transition}: the method is
     * an operation, and a check is declared on a method of its own.
     */
    void checkNotOnOperation(ExecutableElement method, AnnotationMirror check) {
        DiagnosticAnchor.of(method, check).report(diagnostics, DiagnosticCode.SG514,
                method.getSimpleName() + " carries a"
                + " Transition and a Check: a Check is declared on a method of its own, apart from the operation it"
                + " checks");
    }

    /**
     * Whether a method of {@code facade}, whatever its modifiers, carries a {@code Transition} of the facade's own
     * vocabulary that names {@code identifier}. When no operation executes that identifier, the operation the method
     * declares was refused, as {@code SG504}, {@code SG703} or an error of one of its edges, which was reported.
     */
    boolean declaredOnAMethod(TypeElement facade, TransitionName identifier, MachineTypes types) {
        for (ExecutableElement method : ElementFilter.methodsIn(facade.getEnclosedElements())) {
            for (AnnotationMirror transition : own(method, VocabularyKind.TRANSITION, facade)) {
                Optional<TransitionName> named = annotations.find(transition, Transition.ID)
                        .flatMap((AnnotationValue value) -> TypedValues.transition(value, types));
                if (named.isPresent() && named.get().equals(identifier)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Every vocabulary of {@code kind} on {@code element} that was generated for {@code facade}. Reports nothing. */
    List<AnnotationMirror> own(Element element, VocabularyKind kind, TypeElement facade) {
        List<AnnotationMirror> own = new ArrayList<>();
        for (AnnotationMirror mirror : vocabulary.findAll(element, kind)) {
            TypeElement declaration = (TypeElement) mirror.getAnnotationType().asElement();
            AnnotationMirror metadata = annotations.find(declaration, GeneratedVocabulary.class).orElseThrow();
            TypeMirror machine = TypedValues.classLiteral(annotations.value(metadata,
                    AnnotationElement.GeneratedVocabulary.MACHINE));
            if (machine instanceof DeclaredType declared && declared.asElement().equals(facade)) {
                own.add(mirror);
            }
        }
        return own;
    }

    /** Whether one of {@code edges} is of {@code identifier} and carries the mark {@code kind} reads. */
    static boolean marked(List<TransitionModel> edges, TransitionName identifier, Predicate<TransitionModel> kind) {
        for (TransitionModel edge : edges) {
            if (edge.transitionId().equals(identifier) && kind.test(edge)) {
                return true;
            }
        }
        return false;
    }

    /**
     * SG514 at {@code check} unless {@code identifier} is still unchecked: an operation or a gate has one check at
     * most.
     */
    private boolean claims(ExecutableElement method, AnnotationMirror check, TransitionName identifier,
            Map<TransitionName, ExecutableElement> checked) {
        if (!checked.containsKey(identifier)) {
            checked.put(identifier, method);
            return true;
        }
        DiagnosticAnchor.of(method, check).report(diagnostics, DiagnosticCode.SG514, method.getSimpleName() + " checks "
                + identifier + ", which " + checked.get(identifier).getSimpleName() + " checks already: an operation"
                + " or a gate has one Check at most");
        return false;
    }

    /**
     * SG513 unless {@code method} is declared as {@code Eligibility<E, S, T> method(E)}, or as
     * {@code Eligibility<E, S, T> method(E, I)} when {@code operation} takes an input of the type {@code I}, without
     * varargs or type parameters of its own. Types are compared as javac resolved them.
     */
    private boolean repeats(ExecutableElement method, OperationModel operation, MachineTypes types) {
        List<? extends VariableElement> parameters = method.getParameters();
        DeclaredType eligibility = signatures.declared(Eligibility.class, types.entity(), types.states(),
                types.transitions());
        boolean shaped = parameters.size() == (operation.inputType().isPresent() ? 2 : 1) && !method.isVarArgs()
                && method.getTypeParameters().isEmpty();
        if (shaped && signatures.same(parameters.get(0).asType(), types.entity())
                && operation.inputType().map((TypeMirror input) -> signatures.same(parameters.get(1).asType(), input))
                        .orElse(true)
                && signatures.same(method.getReturnType(), eligibility)) {
            return true;
        }
        MemberName name = ElementNames.member(method);
        diagnostics.error(DiagnosticCode.SG513, name + " must be declared as Eligibility<" + types.entityName() + ", "
                + types.statesName() + ", " + types.transitionsName() + "> " + name + "(" + types.entityName()
                + operation.inputType().map((TypeMirror input) -> ", " + input).orElse("") + "), the parameters of "
                + operation.name(), method);
        return false;
    }

    /**
     * SG513 unless {@code method}, the check of a gate, is declared as {@code Eligibility<E, S, T> method(E)} or as
     * {@code Eligibility<E, S, T> method(E, I)} for any type {@code I}, without varargs or type parameters of its own.
     */
    private boolean gateShaped(ExecutableElement method, MachineTypes types) {
        List<? extends VariableElement> parameters = method.getParameters();
        DeclaredType eligibility = signatures.declared(Eligibility.class, types.entity(), types.states(),
                types.transitions());
        if ((parameters.size() == 1 || parameters.size() == 2) && !method.isVarArgs()
                && method.getTypeParameters().isEmpty() && signatures.same(parameters.get(0).asType(), types.entity())
                && signatures.same(method.getReturnType(), eligibility)) {
            return true;
        }
        MemberName name = ElementNames.member(method);
        diagnostics.error(DiagnosticCode.SG513, name + " must be declared as Eligibility<" + types.entityName() + ", "
                + types.statesName() + ", " + types.transitionsName() + "> " + name + "(" + types.entityName()
                + ") or with one input after the entity, which the gate's guards read", method);
        return false;
    }

    /**
     * The check {@code method} declares of {@code identifier}, whose signature is that of the operation it checks, or,
     * when {@code gate}, the one it declares for the gate's guards.
     */
    private static CheckModel model(ExecutableElement method, TransitionName identifier, boolean gate) {
        Optional<VariableElement> input = method.getParameters().size() == 2
                ? Optional.of(method.getParameters().get(1)) : Optional.empty();
        return new CheckModel(ElementNames.member(method), identifier,
                ElementNames.parameter(method.getParameters().get(0)), input.map(ElementNames::parameter),
                input.map(VariableElement::asType), gate);
    }
}
