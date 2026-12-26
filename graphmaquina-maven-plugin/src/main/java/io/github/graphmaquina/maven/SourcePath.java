package io.github.graphmaquina.maven;

import lombok.NonNull;

import java.util.List;
import java.util.stream.Collectors;

/**
 * The path of a file or a directory relative to the source root that holds it, its names separated by {@code /} on
 * every platform. It is no {@link java.nio.file.Path}, whose separator is the one of the platform, and it is not the
 * path as the scanner of the compiler spells it either, which {@link SourcePatterns} derives from it.
 *
 * @param value the path, such as {@code fx/Orders.java}
 */
record SourcePath(@NonNull String value) {

    /** What the name of every Java source ends with. */
    static final String JAVA_SUFFIX = ".java";

    /** The path whose names are {@code names}, in their order. */
    static SourcePath of(List<PathName> names) {
        return new SourcePath(names.stream().map(PathName::value).collect(Collectors.joining("/")));
    }

    @Override
    public String toString() {
        return value;
    }
}
