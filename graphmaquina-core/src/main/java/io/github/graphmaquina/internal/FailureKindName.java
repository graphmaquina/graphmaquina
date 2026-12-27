package io.github.graphmaquina.internal;

import io.github.graphmaquina.api.FailureKind;
import lombok.NonNull;

/**
 * The binary name of the class that a recovery rule declares as its failure kind, a valid one or not, for the messages
 * about it. The annotation processor has the name and no class. Not part of the API.
 */
public record FailureKindName(@NonNull String value) {

    /** The name of {@code kind}. */
    public static FailureKindName of(@NonNull Class<? extends FailureKind> kind) {
        return new FailureKindName(kind.getName());
    }

    @Override
    public String toString() {
        return value;
    }
}
