package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.MachineTypes;
import io.github.graphmaquina.processor.model.ReasonConstant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeMirror;

/**
 * Reads an annotation value as the language model already types it: an enum constant is the
 * {@link VariableElement} that declares it and a class literal is the {@link TypeMirror} it names.
 *
 * <p>Nothing here renders a value as text first. A constant read as a string loses the enum it belongs to and a
 * class literal read as a string loses the type it names, so both would have to be resolved again by name,
 * which is exactly what the typed vocabulary exists to avoid.</p>
 */
final class TypedValues {

    private TypedValues() { }

    /**
     * The constant of {@code type}, an enum of the library, that {@code value} holds.
     *
     * @throws IllegalArgumentException if the element it comes from is not declared with an enum type, or if
     *     {@code type} has no such constant
     */
    static <E extends Enum<E>> E enumConstant(AnnotationValue value, Class<E> type) {
        return Enum.valueOf(type, constantName(value).value());
    }

    /**
     * The name of the enum constant {@code value} holds.
     *
     * @throws IllegalArgumentException if the element it comes from is not declared with an enum type
     */
    static MemberName constantName(AnnotationValue value) {
        if (value.getValue() instanceof VariableElement constant) {
            return new MemberName(constant.getSimpleName().toString());
        }
        throw new IllegalArgumentException(describe(value) + " is not an enum constant");
    }

    /**
     * The constant {@code value} holds for a reason, with the enum that declares it, and empty when it holds anything
     * else: javac has already refused such a value. The element is typed by the one enum the marker of the machine
     * names, so there is no other to compare it with.
     */
    static Optional<ReasonConstant> reason(AnnotationValue value) {
        return value.getValue() instanceof VariableElement constant
                && constant.getEnclosingElement() instanceof TypeElement reasons
                ? Optional.of(new ReasonConstant(reasons, constantName(value))) : Optional.empty();
    }

    /**
     * The type {@code value} names.
     *
     * @throws IllegalArgumentException if the element it comes from is not declared with a class type
     */
    static TypeMirror classLiteral(AnnotationValue value) {
        if (value.getValue() instanceof TypeMirror type) {
            return type;
        }
        throw new IllegalArgumentException(describe(value) + " is not a class literal");
    }

    private static String describe(AnnotationValue value) {
        return "the annotation value " + value;
    }

    /**
     * The symbol {@code value} names, and empty when javac could not read it as a class literal: javac has already
     * reported such a value, and no code wraps that report in one of its own.
     */
    static Optional<TypeMirror> symbol(AnnotationValue value) {
        return value.getValue() instanceof TypeMirror type ? Optional.of(type) : Optional.empty();
    }

    /**
     * The state of {@code machine} that {@code value} holds, and empty when it holds anything else or a constant of
     * another enum. The enum is compared by identity, not by name, so a constant only names a state of the machine
     * that declares it; javac has already refused what this returns empty for, and no code wraps that refusal in one
     * of its own.
     */
    static Optional<StateName> state(AnnotationValue value, MachineTypes machine) {
        return constant(value, machine.statesElement(), StateName::new);
    }

    /** The states of an array element, and empty when one of its values is not a state of {@code machine}. */
    static Optional<List<StateName>> states(List<AnnotationValue> values, MachineTypes machine) {
        return constants(values, machine.statesElement(), StateName::new);
    }

    /** The identifier of {@code machine} that {@code value} holds, read as {@link #state} reads a state. */
    static Optional<TransitionName> transition(AnnotationValue value, MachineTypes machine) {
        return constant(value, machine.transitionsElement(), TransitionName::new);
    }

    /** The identifiers of an array element, and empty when one of its values is not one of {@code machine}. */
    static Optional<List<TransitionName>> transitions(List<AnnotationValue> values, MachineTypes machine) {
        return constants(values, machine.transitionsElement(), TransitionName::new);
    }

    private static <N> Optional<N> constant(AnnotationValue value, TypeElement declaring,
            Function<String, N> fromText) {
        return value.getValue() instanceof VariableElement constant
                && constant.getEnclosingElement().equals(declaring)
                ? Optional.of(fromText.apply(constant.getSimpleName().toString())) : Optional.empty();
    }

    private static <N> Optional<List<N>> constants(List<AnnotationValue> values, TypeElement declaring,
            Function<String, N> fromText) {
        List<N> names = new ArrayList<>();
        for (AnnotationValue value : values) {
            Optional<N> read = constant(value, declaring, fromText);
            if (read.isEmpty()) {
                return Optional.empty();
            }
            names.add(read.get());
        }
        return Optional.of(List.copyOf(names));
    }

    /**
     * The one value of the array {@code element} of {@code declared}, which is how an annotation declares
     * something the model holds at most once: none is empty, one is that value, and more is empty after reporting
     * {@code SG607}. Reading the first, or the last, of several would silently drop a declaration the author wrote.
     */
    static <E extends AnnotationElement> Optional<AnnotationValue> optional(Annotations.Values<E> declared, E element,
            DiagnosticAnchor anchor, Diagnostics diagnostics) {
        List<AnnotationValue> values = declared.array(element);
        if (values.size() > 1) {
            anchor.report(diagnostics, DiagnosticCode.SG607,
                    element.memberName() + " declares " + values.size() + " values but holds one at most");
            return Optional.empty();
        }
        return values.isEmpty() ? Optional.empty() : Optional.of(values.get(0));
    }
}
