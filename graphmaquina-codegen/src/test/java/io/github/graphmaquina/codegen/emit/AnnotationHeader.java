package io.github.graphmaquina.codegen.emit;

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

    /** The line itself, without its indentation. */
    @Override
    public String toString() {
        return START + name + END;
    }
}
