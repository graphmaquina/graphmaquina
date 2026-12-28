package io.github.graphmaquina.processor.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.VariableName;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The text of a generated file as {@link SourceWriter} answers it: its lines at their indentation, its documentation
 * comments within the width it promises, and nothing but printable ASCII.
 */
class SourceWriterTest {

    /** A documentation text of exactly the width one line takes. */
    private static final String FULL_LINE = "word ".repeat(19) + "words";

    /** Every call answers the writer, so a file is written as one chain. */
    @Test
    void aFileIsWrittenAsOneChain() {
        String source = new SourceWriter()
                .packageDeclaration(new PackageName("fx"))
                .javadoc("A type.", List.of())
                .open("interface Type")
                .javadoc("An operation.", List.of(new DocTag.Param(new VariableName("text"), "the text"),
                        new DocTag.Return("the answer")))
                .line("String answer(String text);")
                .close()
                .blank()
                .line("// end")
                .toString();

        assertEquals("""
                package fx;

                /** A type. */
                interface Type {
                    /**
                     * An operation.
                     *
                     * @param text the text
                     * @return the answer
                     */
                    String answer(String text);
                }

                // end
                """, source);
    }

    @Test
    void theUnnamedPackageIsNotDeclared() {
        assertEquals("class Type;\n", new SourceWriter().packageDeclaration(PackageName.UNNAMED).line("class Type;")
                .toString());
    }

    @Test
    void aDocumentationTextTakesOneLineUpToItsWidth() {
        assertEquals(100, FULL_LINE.length());

        assertEquals("/** " + FULL_LINE + " */\n", new SourceWriter().javadoc(FULL_LINE, List.of()).toString());
        assertEquals("/**\n * " + FULL_LINE.substring(0, 94) + "\n * wordsy\n */\n",
                new SourceWriter().javadoc(FULL_LINE + "y", List.of()).toString());
    }

    @Test
    void aWrappedLineIsFilledUpToTheWidth() {
        assertEquals("/**\n * " + FULL_LINE + "\n * more\n */\n",
                new SourceWriter().javadoc(FULL_LINE + " more", List.of()).toString());
    }

    /** A long name cannot be broken, so it takes a line of its own, with no empty one before it. */
    @Test
    void aWordWiderThanALineTakesItsOwn() {
        String name = "n".repeat(101);

        assertEquals("/**\n * " + name + "\n * is long\n */\n",
                new SourceWriter().javadoc(name + " is long", List.of()).toString());
    }

    /** The space and the tilde are the first and the last printable characters; the next one is escaped. */
    @Test
    void onlyPrintableAsciiIsWrittenAsItIs() {
        assertEquals("a ~ \\u007f \\u00e9 \\u001f\n", new SourceWriter().line("a ~ \u007f \u00e9 \u001f").toString());
    }

    /** No encoding represents an unpaired surrogate, not even UTF-8, so it is escaped as any other UTF-16 unit is. */
    @Test
    void anUnpairedSurrogateIsEscaped() {
        assertEquals("half \\ud800 pair\n", new SourceWriter().line("half \uD800 pair").toString());
    }

    /**
     * A backslash starts a Unicode escape only after an even run of backslashes. A literal doubles every backslash of
     * its text, so the escape of a character that follows one still reads as that character, and the text of an escape
     * that follows one still reads as text.
     */
    @Test
    void anEscapeInALiteralFollowsAnEvenRunOfBackslashes() {
        assertEquals("\"\\\\\\u20ac and \\\\u0041\"\n",
                new SourceWriter().line(new StringLiteral("\\\u20ac and \\u0041").toString()).toString());
    }
}
