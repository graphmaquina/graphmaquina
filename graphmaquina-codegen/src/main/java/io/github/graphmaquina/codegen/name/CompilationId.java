package io.github.graphmaquina.codegen.name;

import lombok.NonNull;

/**
 * The identity of the compilation of one source set, such as {@code io.github.graphmaquina:example:main}, as the build
 * gives it. It is never normalized: the name of the carrier is a digest of its exact text.
 */
public record CompilationId(@NonNull String value) implements Comparable<CompilationId> {

    @Override
    public int compareTo(CompilationId other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
