package io.github.graphmaquina.codegen.name;

import java.util.Locale;
import lombok.NonNull;

/** The simple name of a member of a type: a method, a field, a property or an element of an annotation. */
public record MemberName(@NonNull String value) implements Comparable<MemberName> {

    /** The name in camel case of the member {@code constant} stands for: {@code failsOn} for {@code FAILS_ON}. */
    public static MemberName of(@NonNull Enum<?> constant) {
        StringBuilder name = new StringBuilder();
        for (String word : constant.name().split("_")) {
            name.append(name.isEmpty() ? word.toLowerCase(Locale.ROOT)
                    : word.charAt(0) + word.substring(1).toLowerCase(Locale.ROOT));
        }
        return new MemberName(name.toString());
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
