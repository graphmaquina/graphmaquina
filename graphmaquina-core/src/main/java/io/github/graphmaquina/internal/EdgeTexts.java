package io.github.graphmaquina.internal;

import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import lombok.NonNull;

/**
 * How the library prints an edge in a message or a log line, {@code FROM -ID-> TO}, and a state of a machine,
 * {@code <machine>.<STATE>}, each constant of the application by its {@code name()}, never through a
 * {@code toString()} that may be overridden. Not part of the API.
 */
public final class EdgeTexts {

    private EdgeTexts() { }

    /** {@code FROM -ID-> TO}. */
    public static String describe(@NonNull Enum<?> from, @NonNull Enum<?> transition, @NonNull Enum<?> to) {
        return describe(from.name(), transition.name(), to.name());
    }

    /** {@code FROM -ID-> TO}. */
    public static String describe(@NonNull StateName from, @NonNull TransitionName transition, @NonNull StateName to) {
        return describe(from.value(), transition.value(), to.value());
    }

    /** {@code FROM -ID-> TO}, for an edge that may lack an end, which the caller has already put into words. */
    public static String describe(@NonNull String fromText, @NonNull String transitionText, @NonNull String toText) {
        return fromText + " -" + transitionText + "-> " + toText;
    }

    /** {@code FROM -ID->}, which names an edge by its key, without its destination. */
    public static String describeKey(@NonNull Enum<?> from, @NonNull Enum<?> transition) {
        return from.name() + " -" + transition.name() + "->";
    }

    /** {@code FROM -ID->}, which names an edge by its key, without its destination. */
    public static String describeKey(@NonNull StateName from, @NonNull TransitionName transition) {
        return from + " -" + transition + "->";
    }

    /** {@code <machine>.<STATE>}, which names a state in its machine. */
    public static String describeState(@NonNull MachineKey<?, ?, ?> machine, @NonNull Enum<?> state) {
        return describeState(new MachineName(machine.toString()), StateName.of(state));
    }

    /** {@code <machine>.<STATE>}, which names a state in its machine. */
    public static String describeState(@NonNull MachineName machine, @NonNull StateName state) {
        return machine + "." + state;
    }
}
