package io.github.graphmaquina.codegen.name;

import lombok.NonNull;

/** The name of a type alone, without the package or the type that declares it. */
public record SimpleName(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
