package io.github.graphmaquina.name;

import lombok.NonNull;

/** The name of a post-commit hook, as drawings, logs and messages report it. */
public record HookName(@NonNull String value) implements CallbackName, Comparable<HookName> {

    /** Refuses a blank text. */
    public HookName {
        if (value.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
    }

    @Override
    public int compareTo(HookName other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
