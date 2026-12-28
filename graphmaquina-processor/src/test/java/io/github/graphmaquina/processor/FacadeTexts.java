package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.name.TransitionName;
import lombok.RequiredArgsConstructor;

/**
 * The texts of the shared facades that several test files replace or write alike, and the parameters a method of the
 * facade {@code Docs} is declared with.
 */
final class FacadeTexts {

    /** The result of an operation of {@code Docs}, as its facade spells it. */
    static final RenderedType OUTCOME = new RenderedType("Outcome<Doc, DocStatus, DocTransition>");

    /** The result of a check over {@code Docs}, by its full name. */
    static final RenderedType ELIGIBILITY =
            new RenderedType("io.github.graphmaquina.api.Eligibility<Doc, DocStatus, DocTransition>");

    /** What the machine of the documents extends. */
    static final RenderedType DOCS_MACHINE = new RenderedType("Machine<Doc, DocStatus, DocTransition>");

    /** The start of the declaration of {@code Docs}, below its annotations. */
    static final String DECLARATION = "public interface Docs";

    /** That declaration whole, up to its members. */
    static final String OPENING = DECLARATION + " extends " + DOCS_MACHINE + " {\n";

    /** What the machine of the pages extends. */
    static final RenderedType PAGES_MACHINE = new RenderedType("Machine<Page, PageStatus, PageTransition>");

    /** The edge that submits a draft, where it declares nothing more. */
    static final String SUBMIT_EDGE = submitEdge(EdgeElements.NONE);

    /** The edge that sends a review back, where it declares nothing more. */
    static final String RETURN_EDGE = returnEdge(EdgeElements.NONE);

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
    static final String GENERATED_MACHINE = "@GenerateGraphApi(reasons = Refusal.class)\n";

    /** The line of the shared set that holds the machine of the pages. */
    static final String PAGES_ACCESSOR = "    Pages pages();\n";

    /** The line of the operation of {@code Bookings}, in one compilation or compiled against a jar. */
    static final String BOOK_LINE =
            "    Outcome<Booking, BookingStatus, BookingTransition> book(Booking booking);\n";

    /** The element by which a definition allows the cycle its reviews take part in. */
    static final String REVIEW_CYCLE = "allowsCycle = REVIEW";

    /** The line that makes the method below it the check of the operation that publishes. */
    static final String PUBLISH_CHECK = "    @DocsGraph.Check(id = PUBLISH)\n";

    /** The start of the declaration of the shared set, below its annotation. */
    static final String LIBRARY_DECLARATION = "public interface Library extends Machines";

    /** The edge by which a review returns to itself. */
    static final String SELF_LOOP_EDGE = "@DocsGraph.Transition(id = RETURN, from = REVIEW, to = REVIEW)";

    /** The line of the operation that submits a draft. */
    static final String SUBMIT_LINE = "    " + OUTCOME + " submit(Doc doc);\n";

    /** That operation with its edge, as the shared facades declare it. */
    static final String SUBMIT = "    " + SUBMIT_EDGE + "\n" + SUBMIT_LINE;

    /** The operation that archives a publication, with its asynchronous edge, as the shared facades declare it. */
    static final String ARCHIVE = """
                @DocsGraph.Transition(id = ARCHIVE, from = PUBLISHED, to = ARCHIVED, \
            action = DocActionsRefs.ArchiveAsync.class, timeout = @Timeout(seconds = 2))
                Outcome<Doc, DocStatus, DocTransition> archive(Doc doc);
            """;

    /** The accessor of a set for the reviews of the documents. */
    static final String REVIEWS_ACCESSOR = "    Reviews reviews();\n";

    /** The element by which an edge runs the asynchronous action {@code archive}. */
    static final String ARCHIVE_ACTION = "action = DocActionsRefs.Archive.class";

    /** The element by which a watch or the exit of a sub-machine executes the edge that publishes. */
    static final String EXECUTES_PUBLISH = "transition = PUBLISH";

    /** The element by which the definition of {@code Docs} starts at the drafts. */
    static final String STARTS_AT_DRAFT = "initial = DRAFT";

    /** The element that names the state of a document. */
    static final String STATE_PROPERTY = "state = DocRefs.Status.class";

    /** The element that names the identity of a document. */
    static final String ID_PROPERTY = "id = DocRefs.Id.class";

    /** That element with a symbol that {@code DocRefs} does not declare. */
    static final String UNKNOWN_ID_PROPERTY = "id = DocRefs.Ids.class";

    /** The element by which an edge asks the guard {@code approved}. */
    static final String APPROVED_GUARD = "guards = DocActionsRefs.Approved.class";

    /** The element by which the watch of a document names its pages. */
    static final String WATCHED_PEERS = "peers = DocRefs.Pages.class";

    /** The element by which that watch names the document of a page. */
    static final String WATCHED_OWNER = "owner = PageRefs.Doc.class";

    private FacadeTexts() { }

    /** The start of the declaration of a check of {@code id}, up to the name of its method. */
    static String checkOf(TransitionName id) {
        return "    @DocsGraph.Check(id = " + id + ")\n    " + ELIGIBILITY + " ";
    }

    /** {@link #SUBMIT_EDGE} that also declares {@code elements}. */
    static String submitEdge(EdgeElements elements) {
        return "@DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW" + elements.elements() + ")";
    }

    /** {@link #RETURN_EDGE} that also declares {@code elements}. */
    static String returnEdge(EdgeElements elements) {
        return "@DocsGraph.Transition(id = RETURN, from = REVIEW, to = DRAFT" + elements.elements() + ")";
    }

    /** The edge that publishes a review with {@link #PUBLISH_ACTION} and declares {@code elements} after it. */
    static String publishEdge(EdgeElements elements) {
        return "@DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED, " + PUBLISH_ACTION
                + elements.elements() + ")";
    }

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
