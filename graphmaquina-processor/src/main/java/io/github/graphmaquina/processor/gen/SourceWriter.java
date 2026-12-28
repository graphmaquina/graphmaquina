package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.codegen.internal.JavaSyntax;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.SpelledName;
import java.util.List;
import javax.lang.model.element.Modifier;

/**
 * Minimal indented text builder for generated sources. Lines end with "\n".
 *
 * <p>The source it answers holds printable ASCII and line feeds only: every other character, in a name or in a
 * text, is written as the Unicode escape javac reads in any encoding, one per UTF-16 unit, an unpaired surrogate
 * included. javac's {@code Filer} writes a generated source in the encoding of the compilation and replaces a
 * character that encoding cannot represent with {@code ?}, which would change a text and break a name. A backslash
 * starts such an escape only after an even run of backslashes, and a generated source holds a backslash only in a
 * string or character literal, written by {@link StringLiteral} or by javac's own rendering of an annotation value,
 * where backslashes come in pairs or start an escape sequence; so no escape written here follows an odd run.</p>
 */
final class SourceWriter {

    /**
     * The longest text of a documentation comment written on one line; a longer one, or one with block tags, takes
     * the multi-line form, wrapped at this width. The bound stays below what one emitted line can hold within 120
     * columns at the indentation of a member of a nested class.
     */
    private static final int DOC_LINE_WIDTH = 100;

    private final StringBuilder text = new StringBuilder();
    private int depth;

    SourceWriter line(String content) {
        if (!content.isEmpty()) {
            text.append("    ".repeat(depth));
        }
        text.append(content).append('\n');
        return this;
    }

    /** A member declared with {@code modifiers} on one line. */
    SourceWriter line(String declaration, Modifier... modifiers) {
        return line(JavaSyntax.renderModifiers(modifiers) + declaration);
    }

    /** The annotation {@code type}, without arguments, on a line of its own. */
    SourceWriter annotation(SpelledName type) {
        return line("@" + type);
    }

    /** The same with {@code argumentSource}. */
    SourceWriter annotation(SpelledName type, String argumentSource) {
        return line("@" + type + "(" + argumentSource + ")");
    }

    SourceWriter returns(String expression) {
        return line(JavaText.returnStatement(expression));
    }

    /** Throws a {@code type} whose message is {@code messageExpression}. */
    SourceWriter throwsNew(SpelledName type, String messageExpression) {
        return line(JavaText.throwSource(type) + messageExpression + ");");
    }

    SourceWriter blank() {
        text.append('\n');
        return this;
    }

    /**
     * The package declaration of a file of {@code packageName} and the blank line after it, and nothing for the
     * unnamed package: a compilation unit of the unnamed package declares no package at all.
     */
    SourceWriter packageDeclaration(PackageName packageName) {
        if (!packageName.isUnnamed()) {
            line(JavaSyntax.renderPackage(packageName));
            blank();
        }
        return this;
    }

    /**
     * {@code javadoc} as a documentation comment, then each of {@code tags} after a blank comment line: on one line
     * when there is no tag and the text is at most {@code DOC_LINE_WIDTH} characters, else in the multi-line form, each
     * text wrapped at that width. Every public member of a generated file carries one, with the tags its signature
     * calls for: the author cannot comment a generated file, and a {@code javadoc} run warns about a member without
     * them.
     */
    SourceWriter javadoc(String javadoc, List<DocTag> tags) {
        if (tags.isEmpty() && javadoc.length() <= DOC_LINE_WIDTH) {
            return line("/** " + javadoc + " */");
        }
        line("/**");
        wrap(javadoc);
        if (!tags.isEmpty()) {
            line(" *");
            for (DocTag tag : tags) {
                wrap(tag.toString());
            }
        }
        return line(" */");
    }

    /** Writes {@code text} as lines of a documentation comment, breaking it between words at {@code DOC_LINE_WIDTH}. */
    private void wrap(String text) {
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" ")) {
            if (current.length() > 0 && current.length() + 1 + word.length() > DOC_LINE_WIDTH) {
                line(" * " + current);
                current.setLength(0);
            }
            current.append(current.length() == 0 ? "" : " ").append(word);
        }
        line(" * " + current);
    }

    SourceWriter open(String content) {
        line(content + " {");
        depth++;
        return this;
    }

    /** Opens the body of a member declared with {@code modifiers}. */
    SourceWriter open(String declaration, Modifier... modifiers) {
        return open(JavaSyntax.renderModifiers(modifiers) + declaration);
    }

    /** Opens the body of the class that {@code declaration} names, declared with {@code modifiers}. */
    SourceWriter openClass(String declaration, Modifier... modifiers) {
        return open("class " + declaration, modifiers);
    }

    SourceWriter close() {
        depth--;
        return line("}");
    }

    SourceWriter indent() {
        depth++;
        return this;
    }

    SourceWriter outdent() {
        depth--;
        return this;
    }

    @Override
    public String toString() {
        StringBuilder escaped = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            char unit = text.charAt(index);
            if (unit == '\n' || (unit >= ' ' && unit <= '~')) {
                escaped.append(unit);
            } else {
                escaped.append(JavaSyntax.escapeUnit(unit));
            }
        }
        return escaped.toString();
    }
}
