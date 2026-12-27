package io.github.graphmaquina.test.internal;

import io.github.graphmaquina.internal.Messages;
import io.github.graphmaquina.test.FixedProperty;
import lombok.NonNull;

/** Reference-type token validation shared by recorded input readers and assertions. */
public final class InputTypes {
    private InputTypes() { }

    public static <I> Class<I> referenceType(@NonNull Class<I> type) {
        if (type.isPrimitive()) {
            throw new IllegalArgumentException(FixedProperty.INPUT_TYPE + Messages.PRIMITIVE_TYPE_SUFFIX);
        }
        return type;
    }
}
