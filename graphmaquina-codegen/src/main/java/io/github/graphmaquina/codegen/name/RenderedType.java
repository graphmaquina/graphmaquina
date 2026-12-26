package io.github.graphmaquina.codegen.name;

import lombok.NonNull;

/**
 * A use of a type, written out: a canonical name with its type arguments and array dimensions, a type variable, a
 * primitive type or {@code void}, such as {@code java.util.Map<K, pay.Order>[]}. It is no name, so a type is never
 * looked up by it; the generator and the processor compare the ones they render.
 */
public record RenderedType(@NonNull String value) {

    /** {@code type} without type arguments, a primitive type or an array type included. */
    public static RenderedType of(@NonNull Class<?> type) {
        return new RenderedType(type.getCanonicalName());
    }

    /** {@code type} without type arguments. */
    public static RenderedType of(@NonNull TypeName type) {
        return new RenderedType(type.value());
    }

    /** An array of this type. */
    public RenderedType array() {
        return new RenderedType(value + "[]");
    }

    @Override
    public String toString() {
        return value;
    }
}
