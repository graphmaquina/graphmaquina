package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.codegen.internal.JavaSyntax;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.VariableName;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.processor.model.MachineTypes;
import java.util.List;

/** The Java that several generators write inside a line, each construct spelled here once. */
final class JavaText {

    private JavaText() { }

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
        return ofExpression(names.qualifier(CompanionTypes.LIST), String.join(", ", elementExpressions));
    }

    /** What the factory {@code of} of {@code type} makes of {@code argumentSource}. */
    static String ofExpression(SpelledName type, String argumentSource) {
        return callOfSource(type.value(), argumentSource);
    }

    /** The machine that {@code registry} has under {@code keySource}. */
    static String machineExpression(VariableName registry, String keySource) {
        return callOfSource(registry.value(), keySource);
    }

    private static String callOfSource(String receiverSource, String argumentSource) {
        return receiverSource + ".of(" + argumentSource + ")";
    }

    /** The key of the machine {@code types}. */
    static String keyExpression(Names names, MachineTypes types) {
        return ofExpression(names.qualifier(CompanionTypes.MACHINE_KEY),
                JavaSyntax.renderClassLiteral(names.of(types.entityElement())) + ", "
                + JavaSyntax.renderClassLiteral(names.of(types.statesElement())) + ", "
                + JavaSyntax.renderClassLiteral(names.of(types.transitionsElement())));
    }

    /** The name {@code name} of an action. */
    static String nameExpression(Names names, ActionName name) {
        return nameExpression(names, CompanionTypes.ACTION_NAME, new StringLiteral(name.value()));
    }

    /** The name, of the type {@code nameType}, of the callback the method {@code method} is. */
    static String nameExpression(Names names, TypeName nameType, MemberName method) {
        return nameExpression(names, nameType, new StringLiteral(method.value()));
    }

    private static String nameExpression(Names names, TypeName nameType, StringLiteral label) {
        return newExpression(names.of(nameType), label.toString());
    }

    /** What {@code builder} builds. */
    static String buildExpression(VariableName builder) {
        return builder + ".build()";
    }

    /** The start of the statement that runs its block when {@code conditionSource} holds. */
    static String ifSource(String conditionSource) {
        return "if (" + conditionSource + ")";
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
