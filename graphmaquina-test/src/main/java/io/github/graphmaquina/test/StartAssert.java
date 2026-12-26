package io.github.graphmaquina.test;

import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.SubmachineStart;
import io.github.graphmaquina.test.internal.Checks;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * Chainable, typed assertion over a single {@link SubmachineStart}, obtained from {@link TypedStartsAssert#single()}
 * or {@link TypedStartsAssert#atIndex(int)}. A start puts a child in the initial state of its graph because its parent
 * entered the bound state; it is no hop, so it carries no identifier and runs no hook. The child's states are typed by
 * the key that selected the start, and the parent's by the key {@link #byParent(MachineKey, Object, Enum)} names.
 *
 * @param <P> entity type of the child machine
 * @param <Q> state enum of the child machine
 * @param <U> transition identifier enum of the child machine
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class StartAssert<P, Q extends Enum<Q>, U extends Enum<U>> {

    private final ViewContext context;
    private final SubmachineStart<?, ?, ?> actual;

    /** The state the start put the child in, which is the initial state of the child's graph. */
    public StartAssert<P, Q, U> startedAt(@NonNull Q expected) {
        Checks.equal(context, FixedProperty.INITIAL, expected, actual.initial());
        return this;
    }

    /** The state of the child before the start: its pending state in the call, or else what its getter returned. */
    public StartAssert<P, Q, U> hadPrevious(@NonNull Q expected) {
        Checks.equal(context, FixedProperty.PREVIOUS, expected, actual.previous());
        return this;
    }

    /**
     * The parent whose step entered the bound state: its machine by key, the entity by reference, and the state that
     * holds the binding.
     */
    public <E, S extends Enum<S>, T extends Enum<T>> StartAssert<P, Q, U> byParent(@NonNull MachineKey<E, S, T> key,
            @NonNull E parent, @NonNull S node) {
        Checks.equal(context, FixedProperty.PARENT_KEY, key, actual.parentKey());
        Checks.same(context, FixedProperty.PARENT, parent, actual.parent());
        Checks.equal(context, FixedProperty.NODE, node, actual.node());
        return this;
    }

    /**
     * 0 when the root's step entered the bound state and n when a step n levels deep did; a start that another start
     * caused has that start's depth.
     */
    public StartAssert<P, Q, U> atDepth(int expected) {
        Checks.equal(context, FixedProperty.DEPTH, expected, actual.depth());
        return this;
    }
}
