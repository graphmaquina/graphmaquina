package io.github.graphmaquina.name;

import lombok.NonNull;

/** The name of a state of a machine. */
public record StateName(@NonNull String value) implements Comparable<StateName> {

    /** The name of {@code state}, by its {@code name()}, never by a {@code toString()} the application may override. */
    public static StateName of(@NonNull Enum<?> state) {
        return new StateName(state.name());
    }

    /**
     * Written out because building a graph compares names: the {@code equals} and {@code hashCode} a record is given
     * adapt method handles of the JDK to the library's classes, and the JDK keeps those in a soft cache, so an
     * application server could not unload the library with the application that built the graph.
     */
    @Override
    public boolean equals(Object other) {
        return other instanceof StateName that && value.equals(that.value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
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
