package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * The identity of one compilation, which the generator names its carrier by: the configured one, else
 * {@code groupId:artifactId:sourceSet}.
 *
 * @param value the identity
 */
record CompilationId(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
