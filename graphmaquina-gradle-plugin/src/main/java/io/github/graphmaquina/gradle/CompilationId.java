package io.github.graphmaquina.gradle;

import lombok.NonNull;

/**
 * The identity of one compilation as its request carries it, by default {@code group:name:sourceSet}. A build may give
 * any text, so a type of its own is what keeps it apart from the locations and the charset beside it.
 */
record CompilationId(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
