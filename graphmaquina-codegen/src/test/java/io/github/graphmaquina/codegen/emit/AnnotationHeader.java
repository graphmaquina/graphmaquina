package io.github.graphmaquina.codegen.emit;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import java.util.List;
import java.util.Optional;

/** The line that declares an annotation type nested in a generated vocabulary, written out as the generator lays it. */
record AnnotationHeader(SimpleName name) {

    private static final String START = "public @interface ";
    private static final String END = " {";

    /** The declaration on {@code line}, a line without its indentation; empty if it declares no annotation type. */
    static Optional<AnnotationHeader> of(String line) {
        return line.startsWith(START)
                ? Optional.of(new AnnotationHeader(
                        new SimpleName(line.substring(START.length(), line.indexOf(END)))))
                : Optional.empty();
    }

    /** The names of the annotation types that {@code vocabulary} declares, in the order of its source. */
    static List<TypeName> declaredBy(GeneratedSource vocabulary) {
        return vocabulary.content().lines().map(String::strip).map(AnnotationHeader::of).flatMap(Optional::stream)
                .map((AnnotationHeader header) -> vocabulary.qualifiedName().member(header.name())).toList();
    }

    /**
     * The stripped lines of the nested annotation {@code name} in {@code source}, from the first line after its
     * documentation comment, which carries its metadata, to its closing brace.
     */
    static List<String> declaration(String source, TypeName name) {
        List<String> lines = source.lines().map(String::strip).toList();
        int header = lines.indexOf(new AnnotationHeader(name.simpleName()).toString());
        assertTrue(header > 0, () -> name + " is not declared in:\n" + source);
        int start = lines.subList(0, header).lastIndexOf("*/") + 1;
        int end = header + lines.subList(header, lines.size()).indexOf("}");
        return lines.subList(start, end + 1);
    }

    /** The line itself, without its indentation. */
    @Override
    public String toString() {
        return START + name + END;
    }
}
