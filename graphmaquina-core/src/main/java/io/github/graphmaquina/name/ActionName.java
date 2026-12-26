package io.github.graphmaquina.name;

import lombok.NonNull;

/** The name of an action, as drawings, records, logs and messages report it. */
public record ActionName(@NonNull String value) implements CallbackName, Comparable<ActionName> {

    /** Refuses a blank text. */
    public ActionName {
        if (value.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
    }

    @Override
    public int compareTo(ActionName other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
