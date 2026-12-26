package io.github.graphmaquina.codegen.name;

import lombok.NonNull;

/** The name of a type parameter of a type or a method, such as {@code T}. */
public record TypeParameterName(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
