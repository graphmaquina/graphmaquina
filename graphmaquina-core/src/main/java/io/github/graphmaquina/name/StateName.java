package io.github.graphmaquina.name;

import lombok.NonNull;

/** The name of a state of a machine. */
public record StateName(@NonNull String value) implements Comparable<StateName> {

    /** The name of {@code state}, by its {@code name()}, never by a {@code toString()} the application may override. */
    public static StateName of(@NonNull Enum<?> state) {
        return new StateName(state.name());
    }

    @Override
    public int compareTo(StateName other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
