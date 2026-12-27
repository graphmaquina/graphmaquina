package io.github.graphmaquina.internal;

import lombok.NonNull;

/**
 * What an implementation of a machine's interface may lack: the defaults of the interface refuse it. Not part of the
 * API.
 */
public enum Capability {
    /** A call that carries a second, operation-specific value. */
    OPERATION_INPUT,
    /** Asking whether an identifier would be admitted. */
    ELIGIBILITY_CHECKS,
    /** A call that tries several identifiers in order. */
    CHOICES,
    /** Asking which of several identifiers would be admitted. */
    CHOICE_CHECKS;

    /** Refuses the use of this on an implementation of {@code machine} that lacks it. */
    public String describeMissing(@NonNull Class<?> machine) {
        return "this " + machine.getSimpleName() + " does not support " + Texts.describeWords(this);
    }
}
