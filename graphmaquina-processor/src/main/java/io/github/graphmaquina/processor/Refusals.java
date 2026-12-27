package io.github.graphmaquina.processor;

import io.github.graphmaquina.processor.model.MachineTypes;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;

/**
 * The statements that several checks of the processor write in their diagnostics, each declared once, so that one
 * refusal reads the same wherever it is made.
 */
final class Refusals {

    /** Why a source was never processed, and what to do about it. */
    static final String IMPLICIT_SOURCE_RULE = "javac does not process a source it compiles implicitly, from the"
            + " source path, so pass every source of the compilation to javac";

    /** Refuses an identifier that only another system takes, before what may not name it. */
    static final String EXTERNAL_PREFIX = ", which is external: another system takes it, so no ";

    /** Refuses an identifier that only a check asks, before why. */
    static final String GATE_PREFIX = ", which is a gate: ";

    /** Ends the refusal of a type or a member that the compilation lacks, after what names it. */
    static final String UNDECLARED_SUFFIX = ", which this compilation does not declare";

    /** Ends the refusal of a member that its type lost since it was exported, after what names the member. */
    static final String LOST_MEMBER_SUFFIX = ", which that type no longer declares";

    /** Says that a method carries one annotation of the vocabulary alone, after the name of that annotation. */
    static final String OWN_METHOD_RULE = " is declared on a method of its own";

    /** Ends the shape a method must have. */
    static final String METHOD_SHAPE_RULE = ", without varargs or method type parameters";

    /** Refuses a declaration that is no machine, after its name. */
    static final String MACHINE_INTERFACE_RULE = " must be an interface extending Machine<E, S, T>";

    /** What the type arguments of {@code Machine} must be. */
    static final String MACHINE_TYPES_RULE = " a concrete entity type and two distinct enum types for its states and"
            + " its transition identifiers";

    /** Starts the report of an output that could not be written, before its name. */
    static final String WRITE_FAILED_PREFIX = "could not write ";

    private Refusals() { }

    /** Refuses the parameterized entity of {@code types}, after the name of the machine that declares it. */
    static String describeParameterizedEntity(MachineTypes types) {
        return " declares its entity as " + types.entity() + ", a parameterized type";
    }

    /** Refuses {@code inherited}, an abstract method that {@code facade} inherits and its companion would lack. */
    static String describeUnimplementedByFacade(TypeElement facade, ExecutableElement inherited) {
        return describeUnimplemented(facade, inherited) + "operation, check and choice on " + facade.getSimpleName()
                + " itself";
    }

    /** Refuses {@code inherited}, an abstract method that {@code set} inherits and its companion would lack. */
    static String describeUnimplementedBySet(TypeElement set, ExecutableElement inherited) {
        return describeUnimplemented(set, inherited) + "accessor on " + set.getSimpleName() + " itself";
    }

    private static String describeUnimplemented(TypeElement type, ExecutableElement inherited) {
        return type.getSimpleName() + " inherits the abstract method " + inherited.getSimpleName() + " from "
                + ((TypeElement) inherited.getEnclosingElement()).getQualifiedName()
                + ", which the generated companion would not implement: declare every ";
    }
}
