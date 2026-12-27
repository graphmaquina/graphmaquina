package io.github.graphmaquina.processor;

import lombok.RequiredArgsConstructor;

/**
 * The texts of the shared facades that several test files replace or write alike, and the parameters a method of the
 * facade {@code Docs} is declared with.
 */
final class FacadeTexts {

    /** The result of an operation of {@code Docs}, as its facade spells it. */
    static final String OUTCOME = "Outcome<Doc, DocStatus, DocTransition>";

    /** The operation that publishes a document, as the shared facades declare it. */
    static final String PUBLISH_OPERATION = "publish(Doc doc)";

    /** The terminal state of a definition whose documents end published. */
    static final String ENDS_PUBLISHED = "terminals = PUBLISHED";

    /** The terminal state of a definition whose documents end archived. */
    static final String ENDS_ARCHIVED = "terminals = ARCHIVED";

    /** The line that makes an interface a generated machine. */
    static final String GENERATED_MACHINE = "@GenerateGraphApi\n";

    /** The line of the shared set that holds the machine of the pages. */
    static final String PAGES_ACCESSOR = "    Pages pages();\n";

    private FacadeTexts() { }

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
