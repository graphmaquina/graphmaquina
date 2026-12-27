package io.github.graphmaquina.internal;

import lombok.NonNull;

/**
 * The binary name of a type that an edge declares as an expected failure, for the messages about it. The annotation
 * processor has the name and no class. Not part of the API.
 */
public record ThrowableName(@NonNull String value) {

    /** The name of {@code type}. */
    public static ThrowableName of(@NonNull Class<? extends Throwable> type) {
        return new ThrowableName(type.getName());
    }

    @Override
    public String toString() {
        return value;
    }
}
