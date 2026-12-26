package io.github.graphmaquina.codegen.name;

import lombok.NonNull;

/** The simple name of a member of a type: a method, a field, a property or an element of an annotation. */
public record MemberName(@NonNull String value) implements Comparable<MemberName> {

    @Override
    public int compareTo(MemberName other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
