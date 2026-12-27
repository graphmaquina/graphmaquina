package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The members of a facade the processor refuses, where a second rule could answer too: a refused operation, check or
 * choice is told what refused it and nothing that only follows from it. The machine has an operation, a gate and an
 * external edge, so each member can name any of the three.
 */
class RefusedMembersTest {

    private static final FacadeHeader HEADER = new FacadeHeader("""
            @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED,
                state = DocRefs.Status.class, id = DocRefs.Id.class)
            @DocsGraph.StatePolicy(state = DRAFT, otherwise = "a draft is submitted")
            @DocsGraph.StatePolicy(state = REVIEW, otherwise = "a review is published")
            @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED, external = true)
            """);

    private static final TransitionName SUBMIT = new TransitionName("SUBMIT");
    private static final TransitionName PEEK = new TransitionName("PEEK");

    /** What every message about the shape of a check opens with, up to the parameters it should have. */
    private static final String CHECK_SHAPE = "[" + DiagnosticCode.SG513
            + "] %1$s must be declared as Eligibility<Doc, DocStatus, DocTransition> %1$s(Doc";

    @Test
    void aSecondCheckOfOneOperationIsNotToldOfItsShape() {
        assertErrors(HEADER.with(FacadeTexts.PEEK_GATE),
                check(SUBMIT, "canSubmit(Doc doc)").with(check(SUBMIT, "maySubmit(String text)").source()),
                "[" + DiagnosticCode.SG514 + "] maySubmit checks SUBMIT, which canSubmit checks already: an operation"
                        + " or a gate has one Check at most");
    }

    @Test
    void aCheckOfAnOperationTakesTheEntity() {
        assertErrors(HEADER.with(FacadeTexts.PEEK_GATE), check(SUBMIT, "canSubmit()"),
                CHECK_SHAPE.formatted("canSubmit") + "), the parameters of submit");
    }

    @Test
    void aCheckOfAGateTakesTheEntity() {
        assertErrors(HEADER.with(FacadeTexts.PEEK_GATE), check(PEEK, "canPeek()"),
                CHECK_SHAPE.formatted("canPeek") + ") or with one input after the entity, which the gate's guards"
                        + " read");
    }

    /** The check has a shape the operation's own check could not have, but there is no operation to compare it with. */
    @Test
    void aCheckOfAnOperationThatIsAGateIsNotCompared() {
        assertErrors(HEADER, new FacadeMembers("""
                    @DocsGraph.Transition(id = PEEK, from = REVIEW, to = REVIEW, gate = true)
                    Outcome<Doc, DocStatus, DocTransition> peek(Doc doc);
                """).with(check(PEEK, "canPeek(Doc doc, String reader)").source()),
                "[" + DiagnosticCode.SG517 + "] peek executes PEEK, which is a gate: no operation runs a gate; declare"
                        + " it on the facade and ask it with a Check");
    }

    /** The same for an operation that would run what only another system takes. */
    @Test
    void aCheckOfAnOperationThatIsExternalIsNotCompared() {
        assertErrors(HEADER.replace("@DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED,"
                + " external = true)\n", ""), new FacadeMembers("""
                    @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED, external = true)
                    Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
                """).with(check(TypedFixtures.PUBLISH, "canPublish(Doc doc, String reader)").source()),
                "[" + DiagnosticCode.SG517 + "] publish executes PUBLISH, which is external: another system takes it,"
                        + " so no operation runs it; declare it on the facade");
    }

    @Test
    void aChoiceWithAnotherResultIsNotToldOfItsCandidates() {
        assertErrors(HEADER.with(FacadeTexts.PEEK_GATE),
                new FacadeMembers("    @DocsGraph.Choice({SUBMIT, RETURN})\n    String pick(Doc doc);\n"),
                "[" + DiagnosticCode.SG516 + "] pick must return Outcome<Doc, DocStatus, DocTransition>, to run the"
                        + " choice, or ChoiceEligibility<Doc, DocStatus, DocTransition>, to check it");
    }

    /** The facade declares edges of its own, none of which is of the candidate. */
    @Test
    void aChoiceOfAnIdentifierNoEdgeOfTheFacadeDeclares() {
        assertErrors(HEADER.with(FacadeTexts.PEEK_GATE),
                new FacadeMembers("    @DocsGraph.Choice({SUBMIT, RETURN})\n    " + FacadeTexts.OUTCOME
                        + " pick(Doc doc);\n"),
                "[" + DiagnosticCode.SG516 + "] pick names RETURN, which no edge of Docs declares: each candidate of a"
                        + " Choice is the identifier of an edge");
    }

    private static FacadeMembers check(TransitionName id, String declaration) {
        return new FacadeMembers("    @DocsGraph.Check(id = " + id + ")\n    " + FacadeTexts.ELIGIBILITY + " "
                + declaration + ";\n");
    }

    /** Compiles the machine of {@code header}, its operation {@code submit} and {@code members}. */
    private static void assertErrors(FacadeHeader header, FacadeMembers members, String error) {
        Map<TypeName, String> sources = TypedFixtures.graph(header,
                new FacadeMembers("    " + FacadeTexts.SUBMIT_EDGE + "\n    " + FacadeTexts.OUTCOME
                        + " submit(Doc doc);\n" + members));
        sources.put(FxTypes.DOC_TRANSITION,
                "package fx;\npublic enum DocTransition { SUBMIT, PUBLISH, RETURN, PEEK }\n");

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of(error), result.errors(), result.describe());
    }
}
