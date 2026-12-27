package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.RelativePath;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.vocabulary.VocabularyAnnotation;
import io.github.graphmaquina.internal.EdgeTexts;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.MachineTypes;
import java.io.IOException;
import java.nio.file.Path;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Name;
import javax.lang.model.element.TypeElement;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * The statements that several checks of the processor write in their diagnostics, each declared once, so that one
 * refusal reads the same wherever it is made.
 */
final class Refusals {

    /** Why a source was never processed, and what to do about it. */
    static final String IMPLICIT_SOURCE_RULE = "javac does not process a source it compiles implicitly, from the"
            + " source path, so pass every source of the compilation to javac";

    private Refusals() { }

    /** Refuses the parameterized entity of {@code types}, after the name of the machine that declares it. */
    static String describeParameterizedEntity(MachineTypes types) {
        return " declares its entity as " + types.entity() + ", a parameterized type";
    }

    /** Ends {@code statement}, about a type or a member that the compilation lacks. */
    static String describeUndeclared(String statement) {
        return statement + ", which this compilation does not declare";
    }

    /** Ends {@code statement}, about a member that its type lost since it was exported. */
    static String describeLostMember(String statement) {
        return statement + ", which that type no longer declares";
    }

    /** The companion of {@code declaration}, a facade or a set, named by what it is for. */
    static String describeCompanionOf(SimpleName declaration) {
        return ProcessorSubject.COMPANION.describe() + " of " + declaration;
    }

    /** The watch a facade declares of {@code state}. */
    static String describeWatch(StateName state) {
        return describeWatchOf(state.value());
    }

    /** The same for the watch that {@code machine} declares, in the diagnostic of another declaration. */
    static String describeWatch(MachineName machine, StateName state) {
        return describeWatchOf(EdgeTexts.describeState(machine, state));
    }

    private static String describeWatchOf(String stateText) {
        return "the watch of " + stateText;
    }

    /** The transition {@code identifier} names. */
    static String describeTransition(TransitionName identifier) {
        return "the transition " + identifier;
    }

    /** Refuses {@code type}, a declaration that is no machine. */
    static String describeNoMachine(TypeElement type) {
        return describeNoMachine(type.getSimpleName());
    }

    private static String describeNoMachine(Name type) {
        return type + " must be an interface extending Machine<E, S, T>";
    }

    /** Refuses {@code peer}, a declaration that is no machine or whose machine types do not resolve. */
    static String describeNoPeer(TypeElement peer) {
        return describeMachineTypes(describeNoMachine(peer.getQualifiedName()) + " with");
    }

    /** Refuses {@code facade}, an interface whose machine types do not resolve. */
    static String describeUnresolvedTypes(TypeElement facade) {
        return describeMachineTypes(facade.getSimpleName() + " does not resolve Machine<E, S, T> to");
    }

    /** Ends {@code statement} with what the type arguments of {@code Machine} must be. */
    private static String describeMachineTypes(String statement) {
        return statement + " a concrete entity type and two distinct enum types for its states and its transition"
                + " identifiers";
    }

    /** The type arguments {@code types} gives {@code Machine} and the results over it: {@code <E, S, T>}. */
    static String describeTypeArguments(MachineTypes types) {
        return "<" + types.entityName() + ", " + types.statesName() + ", " + types.transitionsName() + ">";
    }

    /** Refuses {@code method}, an operation of the machine {@code types} that is not declared as one. */
    static String describeOperationShape(ExecutableElement method, MachineTypes types) {
        return describePlain("an operation is declared as Outcome" + describeTypeArguments(types) + " "
                + describeForms(method, types)) + " on input operations";
    }

    /** Refuses {@code method}, a choice of the machine {@code types} that does not take what one takes. */
    static String describeChoiceShape(ExecutableElement method, MachineTypes types) {
        return describePlain(method.getSimpleName() + " must be declared as " + describeForms(method, types)
                + ", the entity and at most one input");
    }

    /** The two forms {@code method} may take, without an input and with one. */
    private static String describeForms(ExecutableElement method, MachineTypes types) {
        String form = method.getSimpleName() + "(" + types.entityName();
        return form + ") or " + form + ", I)";
    }

    private static String describePlain(String shape) {
        return shape + ", without varargs or method type parameters";
    }

    /**
     * Refuses {@code method}, which carries both {@code first} and {@code second}, because {@code alone}, one of the
     * two, is declared on a method of its own.
     */
    static String describeSharedMethod(ExecutableElement method, VocabularyAnnotation first,
                                       VocabularyAnnotation second, VocabularyAnnotation alone) {
        return method.getSimpleName() + " carries a " + first.simpleName() + " and a " + second.simpleName() + ": a "
                + alone.simpleName() + " is declared on a method of its own";
    }

    /** Reports that the source of {@code companion} could not be written, for {@code failure}. */
    static String describeWriteFailure(TypeName companion, IOException failure) {
        return describeUnwritten(companion.value()) + ": " + failure.getMessage();
    }

    /** Reports that {@code companion}, written already, would now be written otherwise. */
    static String describeLateChange(TypeName companion) {
        return describeUnwritten(companion.value()) + " again: a type it depends on came after it was written";
    }

    /** Reports that {@code index}, a file of the class output, could not be written, for {@code failure}. */
    static String describeWriteFailure(RelativePath index, Exception failure) {
        return describeUnwritten(index.value()) + ": " + failure.getMessage();
    }

    /** Reports that the processor inventory could not be written to {@code inventory}, for {@code failure}. */
    static String describeWriteFailure(Path inventory, IOException failure) {
        return describeUnwritten("the processor inventory " + inventory) + ": " + failure.getMessage();
    }

    private static String describeUnwritten(String outputText) {
        return "could not write " + outputText;
    }

    /** What a companion implements, which every method of it is declared on, and what those methods are. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    enum Implemented {
        FACADE("operation, check and choice"),
        SET("accessor");

        private final String membersLabel;
    }

    /**
     * Refuses {@code inherited}, an abstract method that {@code type}, a facade or a set as {@code implemented} says,
     * inherits and its companion would lack.
     */
    static String describeUnimplemented(Implemented implemented, TypeElement type, ExecutableElement inherited) {
        return type.getSimpleName() + " inherits the abstract method " + inherited.getSimpleName() + " from "
                + ((TypeElement) inherited.getEnclosingElement()).getQualifiedName()
                + ", which the generated companion would not implement: declare every " + implemented.membersLabel
                + " on " + type.getSimpleName() + " itself";
    }
}
