package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.processor.model.CheckModel;
import io.github.graphmaquina.processor.model.MachineModel;
import io.github.graphmaquina.processor.model.OperationModel;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes the selector every companion implements for {@code Machine}: {@code execute(entity, transition)} and
 * {@code eligibility(entity, transition)}, which find the operation, or the check, without input that the facade
 * declares for an identifier and call it, and refuse any other identifier.
 */
final class SelectorGenerator {

    private SelectorGenerator() { }

    /**
     * The selector of {@code Machine}: {@code execute(entity, transition)}, a switch over the identifiers of the
     * operations without input, each calling its operation, and {@code eligibility(entity, transition)}, one over the
     * identifiers of the checks without input, each calling its check. Both refuse a null argument through
     * {@code objects}, naming the parameter, and refuse any other identifier with an {@code IllegalArgumentException}
     * that names it and the facade, before anything runs.
     */
    static void write(MachineModel model, Names names, SpelledName objects, SourceWriter out) {
        SpelledName e = names.of(model.types().entityElement());
        SpelledName t = names.of(model.types().transitionsElement());
        SimpleName facade = model.facadeName();
        SpelledName refusal = names.of(CompanionTypes.ILLEGAL_ARGUMENT);
        List<String> operations = new ArrayList<>();
        for (OperationModel operation : model.operations()) {
            if (operation.inputType().isEmpty()) {
                operations.add("case " + operation.transitionId() + " -> " + operation.name() + "(entity);");
            }
        }
        List<String> checks = new ArrayList<>();
        for (CheckModel check : model.checks()) {
            if (check.inputType().isEmpty()) {
                checks.add("case " + check.transitionId() + " -> " + check.name() + "(entity);");
            }
        }
        List<String> tags = List.of("@param entity the entity", "@param transition the identifier");
        out.blank();
        out.javadoc("Runs the operation without input that {@link " + facade + "} declares for {@code transition}, as"
                + " calling it does. It refuses a null argument with a {@code NullPointerException} that names the"
                + " parameter, and any other identifier with an {@code IllegalArgumentException}, before anything"
                + " runs.", tagsWith(tags, "@return the outcome of the operation"));
        out.line("@" + names.of(CompanionTypes.OVERRIDE));
        String arguments = MachineGenerator.renderTypeArguments(model.types(), names);
        out.open("public " + names.of(CompanionTypes.OUTCOME) + arguments + " execute(" + e + " entity, " + t
                + " transition)");
        switchOver(out, objects, refusal, operations, "\" has no operation without input on " + facade + "\"");
        out.blank();
        out.javadoc("Runs the check without input that {@link " + facade + "} declares for {@code transition}, as"
                + " calling it does: it writes no state, runs no action and tells no observer. It refuses a null"
                + " argument with a {@code NullPointerException} that names the parameter, and any other identifier"
                + " with an {@code IllegalArgumentException}, before anything runs.",
                tagsWith(tags, "@return the answer of the check"));
        out.line("@" + names.of(CompanionTypes.OVERRIDE));
        out.open("public " + names.of(CompanionTypes.ELIGIBILITY) + arguments + " eligibility(" + e + " entity, "
                + t + " transition)");
        switchOver(out, objects, refusal, checks, "\" has no check without input on " + facade + "\"");
    }

    /** {@code tagLines} followed by {@code lastLine}. */
    private static List<String> tagsWith(List<String> tagLines, String lastLine) {
        List<String> all = new ArrayList<>(tagLines);
        all.add(lastLine);
        return all;
    }

    /**
     * The body of a selector method, closed: the null checks of its two parameters, then a switch that returns what
     * {@code armStatements} call and refuses any other identifier with a {@code refusal}, whose message is the
     * identifier's name followed by what {@code reasonExpression} gives. Without arms, the refusal alone, since a
     * switch expression needs one result.
     */
    private static void switchOver(SourceWriter out, SpelledName objects, SpelledName refusal,
                                   List<String> armStatements, String reasonExpression) {
        out.line(objects + ".requireNonNull(entity, \"entity\");");
        out.line(objects + ".requireNonNull(transition, \"transition\");");
        String message = "        transition.name() + " + reasonExpression + ");";
        if (armStatements.isEmpty()) {
            out.line("throw new " + refusal + "(");
            out.line(message);
            out.close();
            return;
        }
        out.line("return switch (transition) {");
        out.indent();
        for (String arm : armStatements) {
            out.line(arm);
        }
        out.line("default -> throw new " + refusal + "(");
        out.line(message);
        out.outdent();
        out.line("};");
        out.close();
    }
}
