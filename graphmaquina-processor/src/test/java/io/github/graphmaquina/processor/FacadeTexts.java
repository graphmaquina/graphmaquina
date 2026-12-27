package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.RenderedType;
import lombok.RequiredArgsConstructor;

/**
 * The texts of the shared facades that several test files replace or write alike, and the parameters a method of the
 * facade {@code Docs} is declared with.
 */
final class FacadeTexts {

    /** The result of an operation of {@code Docs}, as its facade spells it. */
    static final String OUTCOME = "Outcome<Doc, DocStatus, DocTransition>";

    /** The result of a check over {@code Docs}, by its full name. */
    static final String ELIGIBILITY = "io.github.graphmaquina.api.Eligibility<Doc, DocStatus, DocTransition>";

    /** The start of the declaration of {@code Docs}, below its annotations. */
    static final String DECLARATION = "public interface Docs";

    /** That declaration whole, up to its members. */
    static final String OPENING = DECLARATION + " extends Machine<Doc, DocStatus, DocTransition> {\n";

    /** What the machine of the pages extends. */
    static final String PAGES_MACHINE = "Machine<Page, PageStatus, PageTransition>";

    /** The edge that submits a draft, where it declares nothing more. */
    static final String SUBMIT_EDGE = "@DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)";

    /** The edge that sends a review back, where it declares nothing more. */
    static final String RETURN_EDGE = "@DocsGraph.Transition(id = RETURN, from = REVIEW, to = DRAFT)";

    /** The line of a gate over the reviews. */
    static final String PEEK_GATE = "@DocsGraph.Transition(id = PEEK, from = REVIEW, to = REVIEW, gate = true)\n";

    /** The marker of the action that publishes a document. */
    static final String PUBLISH_MARKER = "DocActionsRefs.Publish.class";

    /** The element by which an edge runs that action. */
    static final String PUBLISH_ACTION = "action = " + PUBLISH_MARKER;

    /** The element by which an edge runs the hook {@code notified}, after another one. */
    static final String NOTIFIED_HOOK = ", afterCommit = DocActionsRefs.Notified.class";

    /** The element by which an edge goes back to the drafts on a failure, before another one. */
    static final String RETURN_ROUTE = "onFailure = RETURN,";

    /** The operation that publishes a document, as the shared facades declare it. */
    static final String PUBLISH_OPERATION = "publish(Doc doc)";

    /** The line of that operation. */
    static final String PUBLISH_LINE = "    " + OUTCOME + " " + PUBLISH_OPERATION + ";\n";

    /** The terminal state of a definition whose documents end published. */
    static final String ENDS_PUBLISHED = "terminals = PUBLISHED";

    /** The terminal state of a definition whose documents end archived. */
    static final String ENDS_ARCHIVED = "terminals = ARCHIVED";

    /** The line that makes an interface a generated machine. */
    static final String GENERATED_MACHINE = "@GenerateGraphApi\n";

    /** The line of the shared set that holds the machine of the pages. */
    static final String PAGES_ACCESSOR = "    Pages pages();\n";

    /** The element by which a definition allows the cycle its reviews take part in. */
    static final String REVIEW_CYCLE = "allowsCycle = REVIEW";

    /** The line that makes the method below it the check of the operation that publishes. */
    static final String PUBLISH_CHECK = "    @DocsGraph.Check(id = PUBLISH)\n";

    private FacadeTexts() { }

    /** {@link #PUBLISH_OPERATION} with an input of the type {@code input}. */
    static String publishTaking(RenderedType input) {
        return "publish(Doc doc, " + input + " value)";
    }

    /** The parameters a method of the facade {@code Docs} is declared with, those of an operation or others. */
    @RequiredArgsConstructor
    enum Parameters {
        NONE(""),
        ENTITY("Doc doc"),
        ANOTHER_ENTITY("Object doc"),
        INPUT("Doc doc, String reason"),
        WIDER_INPUT("Doc doc, CharSequence reason"),
        TWO_INPUTS("Doc doc, String first, String second"),
        ARRAY_INPUT("Doc doc, String[] reasons"),
        VARARGS("Doc doc, String... reasons");

        private final String text;

        /** The parameters as a declaration spells them, without their parentheses. */
        @Override
        public String toString() {
            return text;
        }
    }
}
