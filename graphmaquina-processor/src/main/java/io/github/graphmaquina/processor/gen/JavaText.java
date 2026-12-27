package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.VariableName;
import io.github.graphmaquina.processor.model.MachineTypes;
import java.util.List;
import javax.lang.model.type.TypeMirror;

/** The Java that several generators write inside a line, each construct spelled here once. */
final class JavaText {

    private JavaText() { }

    /** The class literal of the type {@code typeSource} writes. */
    static String classExpression(String typeSource) {
        return typeSource + ".class";
    }

    /** The class literal of {@code type}. */
    static String classExpression(SpelledName type) {
        return classExpression(type.value());
    }

    /** The class literal of {@code type}, written by its qualified name. */
    static String classExpression(TypeMirror type) {
        return classExpression(TypeSource.render(type));
    }

    /** The field {@code field} of the object that runs. */
    static String fieldExpression(VariableName field) {
        return "this." + field;
    }

    /** A new {@code type} over {@code argumentSource}. */
    static String newExpression(SpelledName type, String argumentSource) {
        return "new " + type + "(" + argumentSource + ")";
    }

    /** {@code checkedExpression}, refused with {@code message} when null; {@code objects} writes {@code Objects}. */
    static String nonNullExpression(SpelledName objects, String checkedExpression, StringLiteral message) {
        return objects + ".requireNonNull(" + checkedExpression + ", " + message + ")";
    }

    /** The same for the variable {@code checked}, refused as {@code declared}, the name its caller knows it by. */
    static String nonNullExpression(SpelledName objects, VariableName checked, VariableName declared) {
        return nonNullExpression(objects, checked.value(), new StringLiteral(declared.value()));
    }

    /** The list of {@code elementExpressions}. */
    static String listExpression(Names names, List<String> elementExpressions) {
        return names.qualifier(CompanionTypes.LIST) + ".of(" + String.join(", ", elementExpressions) + ")";
    }

    /** The key of the machine {@code types}. */
    static String keyExpression(Names names, MachineTypes types) {
        return names.qualifier(CompanionTypes.MACHINE_KEY) + ".of(" + classExpression(names.of(types.entityElement()))
                + ", " + classExpression(names.of(types.statesElement())) + ", "
                + classExpression(names.of(types.transitionsElement())) + ")";
    }

    static String returnStatement(String expression) {
        return "return " + expression + ";";
    }

    /** The body, on the line of its method, that returns {@code expression}. */
    static String returnBody(String expression) {
        return " { " + returnStatement(expression) + " }";
    }

    /** The start of the statement that throws a {@code type}, up to its message. */
    static String throwSource(SpelledName type) {
        return "throw new " + type + "(";
    }
}
