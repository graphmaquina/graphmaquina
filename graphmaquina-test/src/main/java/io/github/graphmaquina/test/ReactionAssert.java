package io.github.graphmaquina.test;

import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.Reaction;
import io.github.graphmaquina.test.internal.Checks;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Chainable, typed assertion over a single {@link Reaction}, obtained from
 * {@link TypedReactionsAssert#single()} or {@link TypedReactionsAssert#atIndex(int)}. A reaction either
 * carries the outcome of a re-evaluation that ran to completion, or is aborted, because the re-evaluation or
 * the lookup of the owner to re-evaluate threw, and carries the cause instead; the two narrowing methods
 * assert which one it was and hand back the view that exposes what only that one carries.
 *
 * @param <E> entity type of the machine
 * @param <S> state enum of the machine
 * @param <T> transition identifier enum of the machine
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class ReactionAssert<E, S extends Enum<S>, T extends Enum<T>> {

    private final ViewContext context;
    private final MachineKey<E, S, T> key;
    private final Reaction actual;

    public DoneReactionAssert<E, S, T> isDone() {
        return new DoneReactionAssert<>(context, key, narrow(Reaction.Done.class));
    }

    public AbortedReactionAssert<E, S, T> isAborted() {
        return new AbortedReactionAssert<>(context, narrow(Reaction.Aborted.class));
    }

    private <V extends Reaction> V narrow(Class<V> variant) {
        return Checks.narrow(context, FixedProperty.KIND, variant, actual);
    }
}
