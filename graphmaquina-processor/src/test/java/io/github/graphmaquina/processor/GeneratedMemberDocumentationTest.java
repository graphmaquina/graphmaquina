package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.MemberName;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The parameters and the result the companion documents on the methods that implement a check or a choice. The methods
 * override those of the facade, so {@code javadoc} warns of nothing they leave out, and only their text tells.
 */
class GeneratedMemberDocumentationTest {

    private static final FacadeHeader HEADER = new FacadeHeader("""
            @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED,
                state = DocRefs.Status.class, id = DocRefs.Id.class)
            @DocsGraph.StatePolicy(state = DRAFT, otherwise = Refusal.DRAFT_SUBMITTED)
            @DocsGraph.StatePolicy(state = REVIEW, otherwise = Refusal.REVIEW_PUBLISHED)
            @DocsGraph.Transition(id = RETURN, from = REVIEW, to = REVIEW, gate = true)
            @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED)
            """);

    private static final FacadeMembers MEMBERS = new FacadeMembers("""
                @DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)
                Outcome<Doc, DocStatus, DocTransition> submit(Doc doc, String text);
                @DocsGraph.Check(id = SUBMIT)
                io.github.graphmaquina.api.Eligibility<Doc, DocStatus, DocTransition> canSubmit(Doc doc, String text);
                @DocsGraph.Check(id = RETURN)
                io.github.graphmaquina.api.Eligibility<Doc, DocStatus, DocTransition> canReturn(Doc doc, String text);
                @DocsGraph.Choice({SUBMIT, PUBLISH})
                Outcome<Doc, DocStatus, DocTransition> move(Doc doc, String text);
                @DocsGraph.Choice({SUBMIT, PUBLISH})
                io.github.graphmaquina.api.ChoiceEligibility<Doc, DocStatus, DocTransition> \
            canMove(Doc doc, String text);
            """);

    @Test
    void checksAndChoicesDocumentTheirInputAndTheirAnswer() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(HEADER, MEMBERS));

        assertTrue(result.success(), result.describe());
        String companion = result.generated(FxTypes.DOCS_RUNTIME);
        assertEquals("@param doc the entity to check @param text the input of the operation"
                + " @return the answer: eligible, or ineligible with the reason",
                tags(companion, new MemberName("canSubmit")));
        assertEquals("@param doc the entity to check @param text the input the gate's guards read"
                + " @return the answer: eligible, or ineligible with the reason",
                tags(companion, new MemberName("canReturn")));
        assertEquals("@param doc the entity of the choice @param text the input of the choice"
                + " @return the outcome: applied or failed, with the candidate that ran as its requested transition,"
                + " or ignored with the refusal of every candidate when none is admitted",
                tags(companion, new MemberName("move")));
        assertEquals("@param doc the entity of the choice @param text the input of the choice"
                + " @return the answer: the candidate chosen, with the refusals of the candidates before it, or the"
                + " refusal of every candidate", tags(companion, new MemberName("canMove")));
    }

    /** The block tags of the comment over {@code method}, on one line. */
    private static String tags(String companion, MemberName method) {
        int declaration = companion.indexOf(" " + method + "(Doc doc, java.lang.String text)");
        assertTrue(declaration > 0, companion);
        String comment = companion.substring(companion.lastIndexOf("/**", declaration),
                companion.lastIndexOf("*/", declaration));
        List<String> lines = comment.lines().map((String line) -> line.strip().replaceFirst("^\\* ?", "")).toList();
        String text = String.join(" ", lines).strip();
        return text.substring(text.indexOf("@param"));
    }
}
