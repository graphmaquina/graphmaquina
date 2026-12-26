package io.github.graphmaquina.dsl;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import lombok.NonNull;

/**
 * The identity of an edge of a {@link MachineOutline}: the pair itself, never its printed form {@code FROM/ID}, which
 * two distinct pairs share as soon as a name holds a {@code /}.
 */
public record EdgeKey(@NonNull StateName from, @NonNull TransitionName transition) {

    /** Written out, with {@link #hashCode()}, for the reason {@link StateName#equals} gives. */
    @Override
    public boolean equals(Object other) {
        return other instanceof EdgeKey that && from.equals(that.from) && transition.equals(that.transition);
    }

    @Override
    public int hashCode() {
        return 31 * from.hashCode() + transition.hashCode();
    }

    /** {@code FROM/ID}, as diagnostics print it. */
    @Override
    public String toString() {
        return from + "/" + transition;
    }
}
