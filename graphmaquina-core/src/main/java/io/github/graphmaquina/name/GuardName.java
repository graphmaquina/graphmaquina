package io.github.graphmaquina.name;

import lombok.NonNull;

/** The name of a guard, as rejections, checks, drawings, logs and messages report it. */
public record GuardName(@NonNull String value) implements CallbackName, Comparable<GuardName> {

    /** Refuses a blank text. */
    public GuardName {
        if (value.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
    }

    @Override
    public int compareTo(GuardName other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
