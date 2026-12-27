package io.github.graphmaquina.codegen.name;

import lombok.NonNull;

/** The simple name of a member of a type: a method, a field, a property or an element of an annotation. */
public record MemberName(@NonNull String value) implements Comparable<MemberName> {

    /** The name in camel case of the member {@code constant} stands for: {@code failsOn} for {@code FAILS_ON}. */
    public static MemberName of(@NonNull Enum<?> constant) {
        String name = SimpleName.of(constant).value();
        return new MemberName(Character.toLowerCase(name.charAt(0)) + name.substring(1));
    }

    @Override
    public int compareTo(MemberName other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
