package io.github.graphmaquina.name;

import lombok.NonNull;

/**
 * The name a machine is shown by in a drawing or a message: {@code Entity/States} for a graph the DSL built, the simple
 * name of its facade for one the annotation processor read. It identifies nothing: {@code MachineKey} does.
 */
public record MachineName(@NonNull String value) implements Comparable<MachineName> {

    @Override
    public int compareTo(MachineName other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
