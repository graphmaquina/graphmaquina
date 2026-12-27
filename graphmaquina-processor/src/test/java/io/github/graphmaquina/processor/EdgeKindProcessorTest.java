package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * {@code gate = true} and {@code external = true} on a generated {@code Transition} reach the edge the companion
 * declares; a gate takes a {@code Check} without any operation, and the facade cannot reach either kind otherwise:
 * an operation of a gate or an external identifier, a check of an external identifier, a gate among the candidates of
 * a choice that runs and an external identifier among those of any choice are {@code SG517}. The edge rules of the
 * kinds are the validator's, so the processor reports them with the DSL's codes.
 */
class EdgeKindProcessorTest {

    private static final FacadeHeader HEADER = new FacadeHeader("""
            @DocsGraph.Definition(initial = DRAFT, terminals = RETIRED, allowsCycle = REVIEW,
                state = DocRefs.Status.class, id = DocRefs.Id.class)
            @DocsGraph.StatePolicy(state = DRAFT, otherwise = "a draft is submitted")
            @DocsGraph.StatePolicy(state = REVIEW, otherwise = "a review is published or returned")
            @DocsGraph.StatePolicy(state = PUBLISHED, otherwise = "a publication is retired by the archive")
            @DocsGraph.Transition(id = RETURN, from = REVIEW, to = DRAFT)
            @DocsGraph.Transition(id = RETIRE, from = PUBLISHED, to = RETIRED, external = true)
            """);

    private static final TransitionName RETIRE = new TransitionName("RETIRE");

    private static final String CHOICE = "io.github.graphmaquina.api.ChoiceEligibility<Doc, DocStatus, DocTransition>";

    /** The method that checks a choice, below the line that names its candidates. */
    private static final String CAN_MOVE = "    " + CHOICE + " canMove(Doc doc);\n";

    /** The line that names the gate and the operation as the candidates of the method below it. */
    private static final String PEEK_OR_PUBLISH = "    @DocsGraph.Choice({PEEK, PUBLISH})\n";

    private static Map<TypeName, String> sources(FacadeHeader header, FacadeMembers members) {
        Map<TypeName, String> sources = TypedFixtures.graph(header, members);
        sources.put(FxTypes.DOC_STATUS, Fixtures.DOC_STATES_WITH_RETIRED);
        sources.put(FxTypes.DOC_TRANSITION, Fixtures.DOC_TRANSITIONS_WITH_RETIRE);
        sources.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);
        sources.put(FxTypes.CONSUMER, """
                package fx;
                import java.util.List;
                public final class Consumer {
                    private Consumer() { }
                    public static List<Boolean> run() {
                        return List.of(DocsRuntime.structure().findTransition(DocStatus.REVIEW, DocTransition.PEEK)
                                        .orElseThrow().gate(),
                                DocsRuntime.structure().findTransition(DocStatus.PUBLISHED, DocTransition.RETIRE)
                                        .orElseThrow().external(),
                                DocsRuntime.structure().findTransition(DocStatus.DRAFT, DocTransition.SUBMIT)
                                        .orElseThrow().gate());
                    }
                }
                """);
        return sources;
    }

    /** Asserts that {@code result} has one {@code SG517}, about {@code misused}. */
    private static void assertSg517(Compilation.Result result, TransitionName misused) {
        assertFalse(result.success(), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG517), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG517, misused.value()), result.describe());
    }

    @Test
    void theFlagsReachTheEdgesAndAGateTakesACheckWithoutOperation() throws Exception {
        Compilation.Result result = Compilation.compileTyped(sources(HEADER.with(FacadeTexts.PEEK_GATE),
                TypedFixtures.REVIEW_OPERATIONS.with("    @DocsGraph.Check(id = PEEK)\n    " + FacadeTexts.ELIGIBILITY
                        + " canPeek(Doc doc, String reader);\n")));

        assertTrue(result.success(), result.describe());
        assertEquals(List.of(true, true, false), result.run(FxTypes.CONSUMER));
    }

    @Test
    void anOperationOfAGateIsSg517() {
        Compilation.Result result = Compilation.compileTyped(sources(HEADER, TypedFixtures.REVIEW_OPERATIONS.with("""
                    @DocsGraph.Transition(id = PEEK, from = REVIEW, to = REVIEW, gate = true)
                    Outcome<Doc, DocStatus, DocTransition> peek(Doc doc);
                """)));

        assertSg517(result, TypedFixtures.PEEK);
        assertTrue(result.hasError(DiagnosticCode.SG517, "peek executes"), result.describe());
    }

    @Test
    void anOperationOfAnExternalIdentifierIsSg517() {
        Compilation.Result result = Compilation.compileTyped(sources(HEADER.replace(
                "@DocsGraph.Transition(id = RETIRE, from = PUBLISHED, to = RETIRED, external = true)\n", ""),
                TypedFixtures.REVIEW_OPERATIONS.with("""
                    @DocsGraph.Transition(id = RETIRE, from = PUBLISHED, to = RETIRED, external = true)
                    Outcome<Doc, DocStatus, DocTransition> retire(Doc doc);
                """)));

        assertSg517(result, RETIRE);
        assertTrue(result.hasError(DiagnosticCode.SG517, "retire executes"), result.describe());
    }

    @Test
    void aCheckOfAnExternalIdentifierIsSg517() {
        assertSg517(Compilation.compileTyped(sources(HEADER.with(FacadeTexts.PEEK_GATE),
                TypedFixtures.REVIEW_OPERATIONS.with("    @DocsGraph.Check(id = RETIRE)\n    " + FacadeTexts.ELIGIBILITY
                        + " canRetire(Doc doc);\n"))), RETIRE);
    }

    @Test
    void aGateAmongTheCandidatesOfARunningChoiceIsSg517() {
        assertSg517(Compilation.compileTyped(sources(HEADER.with(FacadeTexts.PEEK_GATE),
                TypedFixtures.REVIEW_OPERATIONS.with(PEEK_OR_PUBLISH
                        + "    " + FacadeTexts.OUTCOME + " move(Doc doc);\n"))), TypedFixtures.PEEK);
    }

    @Test
    void anExternalIdentifierAmongTheCandidatesOfAChoiceCheckIsSg517() {
        assertSg517(Compilation.compileTyped(sources(HEADER.with(FacadeTexts.PEEK_GATE),
                TypedFixtures.REVIEW_OPERATIONS.with("    @DocsGraph.Choice({RETIRE, PUBLISH})\n" + CAN_MOVE))),
                RETIRE);
    }

    @Test
    void aGateAmongTheCandidatesOfAChoiceCheckCompiles() {
        Compilation.Result result = Compilation.compileTyped(sources(HEADER.with(FacadeTexts.PEEK_GATE),
                TypedFixtures.REVIEW_OPERATIONS.with(PEEK_OR_PUBLISH + CAN_MOVE)));

        assertTrue(result.success(), result.describe());
    }

    @Test
    void aGateWithAnActionIsSg111() {
        Compilation.Result result = Compilation.compileTyped(sources(HEADER.with(
                FacadeTexts.PEEK_GATE.replace(")", EdgeElements.PUBLISH_ACTION.elements() + ")")),
                TypedFixtures.REVIEW_OPERATIONS));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG111), result.describe());
    }
}
