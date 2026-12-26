package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * The id of one execution of a plugin, as the project model names it, such as {@code default-compile}. Refusals name
 * the execution to correct by it.
 *
 * @param value the id
 */
record ExecutionId(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
