package io.github.graphmaquina.codegen.name;

import lombok.NonNull;

/** The name of a type alone, without the package or the type that declares it. */
public record SimpleName(@NonNull String value) implements Comparable<SimpleName> {

    @Override
    public int compareTo(SimpleName other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
