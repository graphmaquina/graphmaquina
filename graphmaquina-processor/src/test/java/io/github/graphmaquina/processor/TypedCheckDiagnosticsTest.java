package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.SharedParts.Parameters;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The checks a facade declares with its generated {@code Check}: what the processor refuses in them. A check is no
 * operation. It names the identifier of one of the facade's operations or of a gate ({@code SG512}), repeats that
 * operation's parameters under the result {@code Eligibility<E, S, T>} ({@code SG513}), and is the only check of that
 * operation, on a method of its own ({@code SG514}). Like any vocabulary, it is read on an abstract method of its own
 * facade only.
 *
 * <p>Every case is an error. Each fixture is otherwise valid, so the error a test expects is the only one the
 * compilation reports; {@link TypedCheckGenerationTest} compiles the checks that are valid. The result is named in
 * full, so no fixture has to import it.</p>
 */
class TypedCheckDiagnosticsTest {

    /** The result of a check over the machine of {@link TypedFixtures#minimal()}. */
    private static final String ELIGIBILITY = "io.github.graphmaquina.api.Eligibility<Doc, DocStatus, DocTransition>";

    /** The operation of {@link TypedFixtures#minimal()}, as its facade spells it. */
    private static final String PUBLISH = "    Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);\n";

    /** What {@code SG512} says after the method and the identifier it checks. */
    private static final String NO_OPERATION = ", which no operation of Docs executes: a Check names the identifier"
            + " of one of the facade's operations, or a gate";

    /** The check of {@link TypedFixtures#PUBLISH} most fixtures declare. */
    private static final MemberName CAN_PUBLISH = new MemberName("canPublish");

    @Test
    void checkOfARecoveryRouteIsNotExecutedByAnyOperation() {
        Map<TypeName, String> sources = minimal(Parameters.ENTITY,
                check(new TransitionName("FAIL"), new MemberName("canFail"), Parameters.ENTITY));
        sources.put(FxTypes.DOC_STATUS, "package fx;\npublic enum DocStatus { DRAFT, PUBLISHED, FAILED }\n");
        sources.put(FxTypes.UNAVAILABLE, "package fx;\n"
                + "public record Unavailable() implements io.github.graphmaquina.api.FailureKind { }\n");
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS)
                .replace(SharedParts.ENDS_PUBLISHED, "terminals = {PUBLISHED, FAILED}")
                .replace("public interface Docs",
                        "@DocsGraph.Transition(id = FAIL, from = DRAFT, to = FAILED)\npublic interface Docs")
                .replace(SharedParts.PUBLISH_ACTION, "action = DocActionsRefs.Publish.class,"
                        + " recoveries = @DocsGraph.Recovery(kind = Unavailable.class, transition = FAIL))"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.hasError(DiagnosticCode.SG512), result.describe());
        assertEquals(List.of("[" + DiagnosticCode.SG512 + "] canFail checks FAIL" + NO_OPERATION), result.errors(),
                result.describe());
    }

    @Test
    void checkOfAnExitIsNotExecutedByAnyOperation() {
        Map<TypeName, String> sources = TypedSubmachineTest.bound(TypedSubmachineTest.BOUND);
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS)
                .replace(PUBLISH, PUBLISH + check(new TransitionName("COMPLETE"), new MemberName("canComplete"),
                        Parameters.ENTITY)));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.hasError(DiagnosticCode.SG512), result.describe());
        assertEquals(List.of("[" + DiagnosticCode.SG512 + "] canComplete checks COMPLETE" + NO_OPERATION),
                result.errors(),
                result.describe());
    }

    @Test
    void checkOfAnUndeclaredIdentifierIsNotExecutedByAnyOperation() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY,
                check(new TransitionName("ARCHIVE"), new MemberName("canArchive"), Parameters.ENTITY)));

        assertTrue(result.hasError(DiagnosticCode.SG512), result.describe());
        assertEquals(List.of("[" + DiagnosticCode.SG512 + "] canArchive checks ARCHIVE" + NO_OPERATION),
                result.errors(), result.describe());
    }

    /** The operation is refused for its signature, and only that refusal is reported: its check adds no SG512. */
    @Test
    void checkOfAnOperationRefusedForItsSignatureReportsThatRefusalAlone() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.TWO_INPUTS,
                check(TypedFixtures.PUBLISH, CAN_PUBLISH, Parameters.ENTITY)));

        assertEquals(List.of("[" + DiagnosticCode.SG504
                + "] an operation is declared as Outcome<Doc, DocStatus, DocTransition> publish(Doc)"
                + " or publish(Doc, I), without varargs or method type parameters on input operations"),
                result.errors(), result.describe());
    }

    /** The operation is refused for an error of its edge, and only that error is reported: its check adds no SG512. */
    @Test
    void checkOfAnOperationRefusedForItsEdgeReportsThatErrorAlone() {
        Map<TypeName, String> sources = minimal(Parameters.ENTITY,
                check(TypedFixtures.PUBLISH, CAN_PUBLISH, Parameters.ENTITY));
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(SharedParts.PUBLISH_ACTION,
                "action = DocActionsRefs.Publish.class, failsOn = Exception.class)"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.hasError(DiagnosticCode.SG302), result.describe());
        assertEquals(1, result.errors().size(), result.describe());
    }

    @Test
    void checkWithoutTheOperationsInputMismatchesItsOperation() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.INPUT,
                check(TypedFixtures.PUBLISH, CAN_PUBLISH, Parameters.ENTITY)));

        assertTrue(result.hasError(DiagnosticCode.SG513), result.describe());
        assertEquals(List.of("[" + DiagnosticCode.SG513
                + "] canPublish must be declared as Eligibility<Doc, DocStatus, DocTransition>"
                + " canPublish(Doc, java.lang.String), the parameters of publish"), result.errors(), result.describe());
    }

    @Test
    void checkWithAnExtraInputMismatchesItsOperation() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY,
                check(TypedFixtures.PUBLISH, CAN_PUBLISH, Parameters.INPUT)));

        assertTrue(result.hasError(DiagnosticCode.SG513), result.describe());
        assertEquals(List.of("[" + DiagnosticCode.SG513
                + "] canPublish must be declared as Eligibility<Doc, DocStatus, DocTransition>"
                + " canPublish(Doc), the parameters of publish"), result.errors(), result.describe());
    }

    @Test
    void checkWithAnotherEntityMismatchesItsOperation() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY,
                check(TypedFixtures.PUBLISH, CAN_PUBLISH, Parameters.ANOTHER_ENTITY)));

        assertTrue(result.hasError(DiagnosticCode.SG513), result.describe());
    }

    @Test
    void checkWithAnotherInputTypeMismatchesItsOperation() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.INPUT,
                check(TypedFixtures.PUBLISH, CAN_PUBLISH, Parameters.WIDER_INPUT)));

        assertTrue(result.hasError(DiagnosticCode.SG513), result.describe());
    }

    @Test
    void checkWithAnotherReturnMismatchesItsOperation() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY, """
                    @DocsGraph.Check(id = PUBLISH)
                    Outcome<Doc, DocStatus, DocTransition> canPublish(Doc doc);
                """));

        assertTrue(result.hasError(DiagnosticCode.SG513), result.describe());
    }

    /** The operation takes a {@code String[]}, so only the varargs of the check sets it apart. */
    @Test
    void varargsCheckMismatchesItsOperation() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ARRAY_INPUT,
                check(TypedFixtures.PUBLISH, CAN_PUBLISH, Parameters.VARARGS)));

        assertTrue(result.hasError(DiagnosticCode.SG513), result.describe());
        assertEquals(List.of("[" + DiagnosticCode.SG513
                + "] canPublish must be declared as Eligibility<Doc, DocStatus, DocTransition>"
                + " canPublish(Doc, java.lang.String[]), the parameters of publish"), result.errors(),
                result.describe());
    }

    @Test
    void checkWithAMethodTypeParameterMismatchesItsOperation() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY,
                "    @DocsGraph.Check(id = PUBLISH)\n    <X> " + ELIGIBILITY + " canPublish(Doc doc);\n"));

        assertTrue(result.hasError(DiagnosticCode.SG513), result.describe());
    }

    @Test
    void twoChecksOfOneOperationAreRefused() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY,
                check(TypedFixtures.PUBLISH, CAN_PUBLISH, Parameters.ENTITY)
                        + check(TypedFixtures.PUBLISH, new MemberName("mayPublish"), Parameters.ENTITY)));

        assertTrue(result.hasError(DiagnosticCode.SG514), result.describe());
        assertEquals(List.of("[" + DiagnosticCode.SG514
                + "] mayPublish checks PUBLISH, which canPublish checks already: an operation or a gate has"
                + " one Check at most"), result.errors(), result.describe());
    }

    /** The method is still read as the operation its Transition declares, so its signature is no further error. */
    @Test
    void transitionAndCheckOnOneMethodAreRefused() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(PUBLISH, "    @DocsGraph.Check(id = PUBLISH)\n"
                + PUBLISH));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.hasError(DiagnosticCode.SG514), result.describe());
        assertEquals(List.of("[" + DiagnosticCode.SG514
                + "] publish carries a Transition and a Check: a Check is declared on a method of"
                + " its own, apart from the operation it checks"), result.errors(), result.describe());
    }

    @Test
    void checkOnADefaultMethodIsRefused() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY, """
                    @DocsGraph.Check(id = PUBLISH)
                    default io.github.graphmaquina.api.Eligibility<Doc, DocStatus, DocTransition> canPublish(Doc doc) {
                        throw new UnsupportedOperationException();
                    }
                """));

        assertTrue(result.hasError(DiagnosticCode.SG504), result.describe());
        assertEquals(List.of("[" + DiagnosticCode.SG504
                + "] canPublish is a default method, so its fx.DocsGraph.Check is never read: a"
                + " Check is declared on an abstract method of Docs"), result.errors(), result.describe());
    }

    /** A method of {@code Machine} is implemented by the companion already, so it can be no check. */
    @Test
    void checkOnARedeclarationOfAMachineMethodIsRefused() {
        Compilation.Result result = Compilation.compileTyped(minimal(Parameters.ENTITY, """
                    @DocsGraph.Check(id = PUBLISH)
                    Outcome<Doc, DocStatus, DocTransition> reevaluate(Doc doc);
                """));

        assertEquals(List.of("[" + DiagnosticCode.SG504
                + "] reevaluate overrides Machine.reevaluate, which the generated companion"
                + " implements already: give the method another name"), result.errors(), result.describe());
    }

    /** The Check of another machine is that machine's vocabulary, so the method carries none of its own facade. */
    @Test
    void checkOfAnotherMachineIsMisplacedVocabulary() {
        Map<TypeName, String> sources = TypedSubmachineTest.bound(TypedSubmachineTest.BOUND);
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(PUBLISH, PUBLISH
                + "    @PagesGraph.Check(id = PageTransition.FINISH)\n    " + ELIGIBILITY + " canFinish(Doc doc);\n"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG606
                + "] fx.PagesGraph.Check is the vocabulary of fx.Pages, not of fx.Docs",
                "[" + DiagnosticCode.SG504 + "] canFinish must carry at least one Transition, Check or Choice of its"
                        + " own graph vocabulary"),
                result.errors(), result.describe());
    }

    /**
     * The minimal fixture with {@code parameters} as those of its operation and {@code members} declared after it.
     * Its identifiers gain {@code FAIL} and {@code ARCHIVE}, which no edge declares.
     */
    private static Map<TypeName, String> minimal(Parameters parameters, String members) {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.DOC_TRANSITION, "package fx;\npublic enum DocTransition { PUBLISH, FAIL, ARCHIVE }\n");
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(PUBLISH,
                "    Outcome<Doc, DocStatus, DocTransition> publish(" + parameters + ");\n" + members));
        return sources;
    }

    /** The check {@code name} of {@code id}, which takes {@code parameters}, over the types of the minimal machine. */
    private static String check(TransitionName id, MemberName name, Parameters parameters) {
        return "    @DocsGraph.Check(id = " + id + ")\n    " + ELIGIBILITY + " " + name + "(" + parameters + ");\n";
    }
}
