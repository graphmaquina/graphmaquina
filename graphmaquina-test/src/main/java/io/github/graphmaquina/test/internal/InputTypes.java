package io.github.graphmaquina.test.internal;

import io.github.graphmaquina.internal.TypeArgument;
import lombok.NonNull;

/** Reference-type token validation shared by recorded input readers and assertions. */
public final class InputTypes {
    private InputTypes() { }

    public static <I> Class<I> referenceType(@NonNull Class<I> type) {
        if (type.isPrimitive()) {
            throw new IllegalArgumentException(TypeArgument.INPUT_TYPE.describePrimitive());
        }
        return type;
    }
}
