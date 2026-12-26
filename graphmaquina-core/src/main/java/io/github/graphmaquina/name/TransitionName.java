package io.github.graphmaquina.name;

import lombok.NonNull;

/** The name of a transition identifier of a machine. */
public record TransitionName(@NonNull String value) implements Comparable<TransitionName> {

    /** The name of {@code transition}, by its {@code name()}, never by a {@code toString()} the application may override. */
    public static TransitionName of(@NonNull Enum<?> transition) {
        return new TransitionName(transition.name());
    }

    /** Written out for the reason {@link StateName#equals} gives. */
    @Override
    public boolean equals(Object other) {
        return other instanceof TransitionName that && value.equals(that.value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public int compareTo(TransitionName other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
