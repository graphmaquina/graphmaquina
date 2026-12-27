package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.codegen.internal.JavaSyntax;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.VariableName;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.CheckModel;
import io.github.graphmaquina.processor.model.MachineModel;
import io.github.graphmaquina.processor.model.OperationModel;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.lang.model.element.Modifier;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Writes the selector every companion implements for {@code Machine}: {@code execute(entity, transition)} and
 * {@code eligibility(entity, transition)}, which find the operation, or the check, without input that the facade
 * declares for an identifier and call it, and refuse any other identifier.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class SelectorGenerator {

    private static final VariableName ENTITY = CompanionVariable.ENTITY.usualName();
    private static final VariableName TRANSITION = CompanionVariable.TRANSITION.usualName();

    /**
     * A method of the selector, named after its constant: what it answers, what its documentation calls the methods of
     * the facade it selects from and says it returns, and what calling one of them does.
     */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private enum Selector {
        EXECUTE(CompanionTypes.OUTCOME, "operation", "the outcome of the operation", CallEffect.RUNS),
        ELIGIBILITY(CompanionTypes.ELIGIBILITY, "check", "the answer of the check", CallEffect.ASKS);

        private final TypeName result;
        private final String label;
        private final String returnedDescription;
        private final CallEffect effect;
    }

    /**
     * The selector of {@code Machine}: {@code execute(entity, transition)}, a switch over the identifiers of the
     * operations without input, each calling its operation, and {@code eligibility(entity, transition)}, one over the
     * identifiers of the checks without input, each calling its check. Both refuse a null argument through
     * {@code objects}, naming the parameter, and refuse any other identifier with an {@code IllegalArgumentException}
     * that names it and the facade, before anything runs.
     */
    static void write(MachineModel model, Names names, SpelledName objects, SourceWriter out) {
        Map<TransitionName, MemberName> operations = new LinkedHashMap<>();
        for (OperationModel operation : model.operations()) {
            if (operation.inputType().isEmpty()) {
                operations.put(operation.transitionId(), operation.name());
            }
        }
        Map<TransitionName, MemberName> checks = new LinkedHashMap<>();
        for (CheckModel check : model.checks()) {
            if (check.inputType().isEmpty()) {
                checks.put(check.transitionId(), check.name());
            }
        }
        method(Selector.EXECUTE, operations, model, names, objects, out);
        method(Selector.ELIGIBILITY, checks, model, names, objects, out);
    }

    /**
     * The method {@code selector}: the null checks of its two parameters, then a switch that returns what each method
     * of the facade that {@code selected} holds for its identifier answers and refuses any other identifier. Without
     * any, the refusal alone, since a switch expression needs one result.
     */
    private static void method(Selector selector, Map<TransitionName, MemberName> selected, MachineModel model,
                               Names names, SpelledName objects, SourceWriter out) {
        SpelledName facade = new SpelledName(model.facadeName().value());
        out.blank();
        out.javadoc("Runs the " + selector.label + " without input that " + JavaSyntax.renderLink(facade)
                + " declares for " + JavaSyntax.renderCode(TRANSITION.value()) + ", as calling it does"
                + selector.effect.describe()
                + ", and any other identifier with an {@code IllegalArgumentException}, before anything runs.",
                List.of(new DocTag.Param(ENTITY, "the entity"), new DocTag.Param(TRANSITION, "the identifier"),
                        new DocTag.Return(selector.returnedDescription)));
        out.annotation(names.of(CompanionTypes.OVERRIDE));
        out.open(names.of(selector.result)
                + MachineGenerator.renderTypeArguments(model.types(), names) + " " + MemberName.of(selector) + "("
                + names.of(model.types().entityElement()) + " " + ENTITY + ", "
                + names.of(model.types().transitionsElement()) + " " + TRANSITION + ")", Modifier.PUBLIC);
        out.line(JavaText.nonNullExpression(objects, ENTITY, ENTITY) + ";");
        out.line(JavaText.nonNullExpression(objects, TRANSITION, TRANSITION) + ";");
        String refusalSource = JavaText.throwSource(names.of(CompanionTypes.ILLEGAL_ARGUMENT));
        String message = "        " + TRANSITION + ".name() + "
                + new StringLiteral(" has no " + selector.label + " without input on " + facade) + ");";
        if (selected.isEmpty()) {
            out.line(refusalSource);
            out.line(message);
            out.close();
            return;
        }
        out.line("return switch (" + TRANSITION + ") {");
        out.indent();
        selected.forEach((TransitionName identifier, MemberName called) ->
                out.line("case " + identifier + " -> " + called + "(" + ENTITY + ");"));
        out.line("default -> " + refusalSource);
        out.line(message);
        out.outdent();
        out.line("};");
        out.close();
    }
}
