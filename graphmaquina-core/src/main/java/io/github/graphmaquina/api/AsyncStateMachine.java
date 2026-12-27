package io.github.graphmaquina.api;

import io.github.graphmaquina.internal.Capability;
import java.util.concurrent.CompletableFuture;
import lombok.NonNull;

/**
 * Asynchronous counterpart of {@link StateMachine}, returning outcomes as futures; {@link StateMachine#async()}
 * submits each call to the machine's executor, which decides the thread it runs on.
 * SPI: the generated facades do not use it; their {@code async(...)} goes through {@link StateMachine#supplyAsync}.
 */
public interface AsyncStateMachine<E, S extends Enum<S>, T extends Enum<T>> {

    CompletableFuture<Outcome<E, S, T>> execute(E entity, T transition);

    CompletableFuture<Outcome<E, S, T>> reevaluate(E entity);

    /**
     * {@link StateMachine#advance}, one automatic attempt, run on the machine's executor with the automatic chains that
     * follow it: the future completes with its outcome, never {@link Outcome.Rejected}, or fails with what it throws. A
     * null entity throws on the calling thread.
     */
    CompletableFuture<Outcome<E, S, T>> advance(E entity);

    /**
     * Same as the two-argument {@code execute}, carrying a second, operation-specific value that guards and
     * actions read back through their context's {@code input} accessors. A {@code null} input is refused on the
     * calling thread, as a {@code null} entity is; a call that carries no input is the two-argument {@code execute}.
     * This default fails the returned future instead of silently dropping any input.
     *
     * @throws NullPointerException if {@code entity}, {@code transition} or {@code input} is null
     */
    default CompletableFuture<Outcome<E, S, T>> execute(@NonNull E entity, @NonNull T transition,
            @NonNull Object input) {
        return CompletableFuture.failedFuture(
                new UnsupportedOperationException(Capability.OPERATION_INPUT.describeMissing(AsyncStateMachine.class)));
    }
}
