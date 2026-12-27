package io.github.graphmaquina.codegen.name;

import java.util.Locale;
import lombok.NonNull;

/** The name of a type alone, without the package or the type that declares it. */
public record SimpleName(@NonNull String value) {

    /** The name in Pascal case of what {@code constant} stands for: {@code StatePolicy} for {@code STATE_POLICY}. */
    public static SimpleName of(@NonNull Enum<?> constant) {
        StringBuilder name = new StringBuilder();
        for (String word : constant.name().split("_")) {
            name.append(word.charAt(0)).append(word.substring(1).toLowerCase(Locale.ROOT));
        }
        return new SimpleName(name.toString());
    }

    @Override
    public String toString() {
        return value;
    }
}
