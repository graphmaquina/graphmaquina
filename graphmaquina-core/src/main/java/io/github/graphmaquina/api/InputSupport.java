package io.github.graphmaquina.api;

import io.github.graphmaquina.internal.TypeArgument;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.NonNull;

/**
 * Cast-and-validate plumbing shared by {@link GuardContext#input(Class)} and
 * {@link TransitionContext#input(Class)}, so the two contexts enforce identical rules for a typed operation
 * input reader. Package-private: neither interface exposes this type.
 */
final class InputSupport {

    private InputSupport() {
    }

    /** Validates {@code type} before evaluating {@code input}, so a bad token fails even with no payload present. */
    static <I> Optional<I> cast(@NonNull Class<I> type, Supplier<Optional<?>> input) {
        requireReference(type);
        return input.get().map(type::cast);
    }

    /**
     * Validates {@code type} as {@link #cast} does, then answers the input when it is an instance of {@code type},
     * the same reference, and empty otherwise.
     */
    static <I> Optional<I> castIfInstance(@NonNull Class<I> type, Supplier<Optional<?>> input) {
        requireReference(type);
        return input.get().filter(type::isInstance).map(type::cast);
    }

    private static void requireReference(Class<?> type) {
        if (type.isPrimitive()) {
            throw new IllegalArgumentException(TypeArgument.INPUT_TYPE.describePrimitive());
        }
    }
}
