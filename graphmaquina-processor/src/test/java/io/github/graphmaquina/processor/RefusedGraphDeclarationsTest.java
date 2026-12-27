package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * What the processor answers to a graph declaration it refuses on its own, before the graph is validated as a whole:
 * the whole list of errors, each with the text the author reads. Every fixture is otherwise valid, so one mistake is
 * told once.
 */
class RefusedGraphDeclarationsTest {

    /** What {@link Fixtures#DOCS_BODY} opens with, the operation that takes a draft to review. */
    private static final String SUBMIT = "    " + FacadeTexts.SUBMIT_EDGE + "\n";

    @Test
    void sg502AFacadeWithoutItsDefinition() {
        assertErrors(Compilation.compileTyped(Fixtures.withDocs(new FacadeHeader(""), new FacadeMembers(""))),
                "[" + DiagnosticCode.SG502
                + "] Docs declares no graph: apply the Definition generated for it, which is the vocabulary its own"
                + " name, states and transitions belong to");
    }

    @Test
    void sg102AnEdgeTheFacadeAndAnOperationBothDeclare() {
        assertErrors(header("@DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)\n"),
                "[" + DiagnosticCode.SG102 + "] the transition SUBMIT leaves DRAFT twice");
    }

    @Test
    void sg102ARejectionDeclaredTwice() {
        assertErrors(header("""
                @DocsGraph.Reject(from = DRAFT, transition = ARCHIVE, reason = "a draft is not archived")
                @DocsGraph.Reject(from = DRAFT, transition = ARCHIVE, reason = "publish it first")
                """), "[" + DiagnosticCode.SG102 + "] the state DRAFT rejects ARCHIVE twice");
    }

    @Test
    void sg103ARejectionWithABlankReason() {
        assertErrors(header("@DocsGraph.Reject(from = DRAFT, transition = ARCHIVE, reason = \" \")\n"),
                "[" + DiagnosticCode.SG103 + "] the rejection of ARCHIVE in DRAFT has a blank reason");
    }

    /** Nothing else is wrong with the edge, and it is not merged into the graph as one that leaves no state. */
    @Test
    void sg507AnEdgeThatLeavesNoState() {
        Compilation.Result result = header("@DocsGraph.Transition(id = ARCHIVE, from = {}, to = ARCHIVED)\n");

        assertEquals(1, result.errors().size(), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG507), result.describe());
    }

    /** The second method is no operation, so the edge it repeats is not counted as declared twice. */
    @Test
    void sg703AnIdentifierTwoOperationsExecuteFromOneState() {
        assertErrors(Compilation.compileTyped(Fixtures.withDocs(Fixtures.DOCS_HEADER, Fixtures.DOCS_BODY.with(SUBMIT
                + "    Outcome<Doc, DocStatus, DocTransition> resubmit(Doc doc);\n"))),
                "[" + DiagnosticCode.SG703 + "] the transition SUBMIT is already executed by submit: one identifier"
                        + " belongs to one operation");
    }

    /** The valid machine of {@link Fixtures} with {@code declarations} added to its header. */
    private static Compilation.Result header(String declarations) {
        return Compilation.compileTyped(Fixtures.withDocs(Fixtures.DOCS_HEADER.with(declarations),
                Fixtures.DOCS_BODY));
    }

    private static void assertErrors(Compilation.Result result, String... errors) {
        assertEquals(List.of(errors), result.errors(), result.describe());
    }
}
