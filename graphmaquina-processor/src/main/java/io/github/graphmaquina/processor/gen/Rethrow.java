package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.codegen.SharedTypeNames;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.VariableName;
import io.github.graphmaquina.processor.model.ElementNames;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;

/**
 * How the lambdas of a companion throw on, unchanged, what the call they make threw and they may not declare: they
 * catch it as {@code failure} and hand it to the private static method {@code method}. A companion none of whose
 * lambdas catches anything has neither.
 */
record Rethrow(MemberName method, VariableName failure) {

    /**
     * The names for the companion of {@code implemented}: {@code failure} takes a name free of {@code taken}, which it
     * joins, and the method is {@code rethrow}, followed by the smallest numeric suffix from {@code 2} that frees it
     * when a method {@code implemented} declares or inherits has it. A static method may not hide an instance method
     * the companion inherits, and a call by a name both have would consider both.
     */
    static Rethrow of(TypeElement implemented, Set<VariableName> taken, Elements elements) {
        VariableName failure = VariableNames.unique(CompanionVariable.FAILURE, taken);
        return new Rethrow(VariableNames.uniqueMethod("rethrow", methodNames(implemented, elements)), failure);
    }

    /** The names of every method {@code type} declares or inherits. */
    static Set<MemberName> methodNames(TypeElement type, Elements elements) {
        Set<MemberName> methods = new LinkedHashSet<>();
        for (ExecutableElement method : ElementFilter.methodsIn(elements.getAllMembers(type))) {
            methods.add(ElementNames.member(method));
        }
        return methods;
    }

    /** The body of a lambda that runs {@code statement}, a whole one, catches {@code caught} and throws it on. */
    String catchingBody(String statement, SpelledName caught) {
        return "{ try { " + statement + " } catch (" + caught + " " + failure + ") { throw " + method + "(" + failure
                + "); } }";
    }

    /**
     * Writes the private method, which throws what it is given unchanged, a checked exception included, through a type
     * variable that a call leaves to javac, which infers it as {@code RuntimeException}. Its own names, {@code X} and
     * {@code failure}, cannot hide what it writes: {@code Throwable}, by its simple name or as
     * {@code java.lang.Throwable}.
     */
    void write(SourceWriter out, Names names) {
        SpelledName throwable = names.of(CompanionTypes.THROWABLE);
        VariableName thrown = CompanionVariable.FAILURE.usualName();
        out.blank();
        out.line("/** Throws what a bound method or an accessor threw, unchanged, which its lambda cannot declare. */");
        out.annotation(names.of(SharedTypeNames.SUPPRESS_WARNINGS), "\"unchecked\"");
        out.open("<X extends " + throwable + "> X " + method + "(" + throwable + " " + thrown
                + ") throws X", Modifier.PRIVATE, Modifier.STATIC);
        out.line("throw (X) " + thrown + ";");
        out.close();
    }
}
