package io.github.graphmaquina.codegen.model;

import java.util.Locale;

/**
 * What a machine passes for each type parameter of {@code Machine<E, S, T>}, in the order {@code Machine} declares
 * them. It prints as the word a diagnostic calls it by, such as {@code state}.
 */
public enum MachineParameter {
    ENTITY, STATE, TRANSITION;

    /** The place of the parameter among the ones {@code Machine} declares, from zero. */
    public int position() {
        return ordinal();
    }

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
