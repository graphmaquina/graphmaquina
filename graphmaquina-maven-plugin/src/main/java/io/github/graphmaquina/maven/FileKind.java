package io.github.graphmaquina.maven;

import java.nio.file.Path;

/**
 * The kinds of file this plugin tells by what their names end with. {@link #toString()} answers that ending, its dot
 * included.
 */
enum FileKind {

    /** A Java source. */
    JAVA,

    /** A class file. */
    CLASS;

    /** Whether {@code file} is named as a file of this kind is. */
    boolean names(Path file) {
        return file.getFileName().toString().endsWith(toString());
    }

    @Override
    public String toString() {
        return "." + Spelling.kebabCase(this);
    }
}
