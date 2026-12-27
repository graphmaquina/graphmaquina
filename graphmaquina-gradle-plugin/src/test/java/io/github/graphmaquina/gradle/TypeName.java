package io.github.graphmaquina.gradle;

import lombok.NonNull;

import java.io.File;
import java.nio.file.Path;

/**
 * The qualified name of a type of a fixture, as its sources spell it. The text of a source, a path and an
 * {@link ArchiveEntry} are none, so none of them stands where a name belongs.
 */
record TypeName(@NonNull String value) {

    /** What the name of a Java source ends with. */
    static final String SOURCE_EXTENSION = ".java";

    /** The name of the type that {@code source} declares, a path relative to its source root. */
    static TypeName ofSource(Path source) {
        String path = source.toString().replace(File.separatorChar, '.');
        return new TypeName(path.substring(0, path.length() - SOURCE_EXTENSION.length()));
    }

    /** Whether {@code file} is a Java source. */
    static boolean isSource(Path file) {
        return file.toString().endsWith(SOURCE_EXTENSION);
    }

    /** This name without its package. */
    String simpleName() {
        return value.substring(value.lastIndexOf('.') + 1);
    }

    /** The package of a type that is nested in no other. */
    String packageName() {
        return value.substring(0, value.lastIndexOf('.'));
    }

    /** The path of the source that declares this type, relative to its source root. */
    Path sourceFile() {
        return Path.of(value.replace('.', '/') + SOURCE_EXTENSION);
    }

    @Override
    public String toString() {
        return value;
    }
}
