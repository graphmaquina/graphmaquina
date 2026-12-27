package io.github.graphmaquina.test.probe;

import io.github.graphmaquina.test.FixedProperty;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.internal.Argument;
import io.github.graphmaquina.test.internal.Checks;
import io.github.graphmaquina.test.internal.RootView;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.BiConsumer;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * The setter a machine writes its state with, wrapped so that a test can watch phase 2 and make one write
 * fail. It is a {@link BiConsumer} and goes straight into {@code StateMachines.from(graph).state(getter,
 * probe)}; the same probe can be given to several machines, and then the call ordinals count the writes of
 * the whole commit in the order the engine made them.
 *
 * <p>Every call is numbered as it is entered, and {@link #failOnCall} arms the failure of exactly one of
 * those numbers: that call throws the given exception instance and never reaches the wrapped setter, so the
 * entity keeps the state it had and the engine reports it as pending. A call is recorded as soon as it is
 * entered, as {@link WriteStatus#RUNNING}, and when the call leaves the probe replaces that record, in the
 * same place, with one that says {@code RETURNED} or {@code THREW}; a record already handed out keeps the
 * status it had. Taking the number and recording the call happen together, so a call never has a number the
 * list does not yet carry. That is what lets a test thread read {@link #writes()} while the engine writes:
 * the list is complete and in entry order at every instant, and a call still inside a blocked setter is
 * listed in its own place rather than missing from the list.
 *
 * <p>The wrapped setter is invoked outside every lock this class takes, so a setter that blocks holds up
 * nothing but its own caller. Configuration is meant to finish before the probe reaches a machine.
 *
 * <p>Call ordinals here count from 1, as {@link #failOnCall} does; the positions of {@link #writes()} and
 * of {@link CallTrace}'s events count from 0. Both numbers are consumer-visible and they do not share a
 * base.
 *
 * @param <E> the entity type of the machine whose setter is wrapped
 * @param <S> the state enum of that machine
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class StateWriteProbe<E, S extends Enum<S>> implements BiConsumer<E, S> {

    private final BiConsumer<? super E, ? super S> delegate;
    private final Map<Integer, RuntimeException> failures = new ConcurrentHashMap<>();
    private final NavigableMap<Integer, StateWrite<E, S>> recorded = new ConcurrentSkipListMap<>();
    private final Object entry = new Object();
    private int entered;

    public static <E, S extends Enum<S>> StateWriteProbe<E, S> wrapping(
            BiConsumer<? super E, ? super S> delegate) {
        return new StateWriteProbe<E, S>(Argument.DELEGATE.require(delegate));
    }

    /**
     * Arms the failure of one call, counting from 1. That call throws this very instance instead of reaching
     * the wrapped setter. Arming the same call twice is a fixture error rather than a replacement, since a
     * silent replacement would hide one of the two exceptions the test meant to observe.
     */
    public StateWriteProbe<E, S> failOnCall(int oneBased, @NonNull RuntimeException failure) {
        if (oneBased < 1) {
            throw new IllegalArgumentException("the call ordinal counts from 1, not " + oneBased);
        }
        RuntimeException armed = failures.putIfAbsent(oneBased, failure);
        if (armed != null) {
            throw new IllegalStateException("call " + oneBased + " already fails with " + armed);
        }
        return this;
    }

    /** The calls recorded so far, copied, so a later call does not change a list already handed out. */
    public List<StateWrite<E, S>> writes() {
        return List.copyOf(recorded.values());
    }

    /**
     * Expects exactly this many calls, raising {@link GraphAssertionError} otherwise, and returns the probe
     * so writes keep chaining. {@link ProbeCalls#assertCount(int)} deliberately returns nothing instead.
     */
    public StateWriteProbe<E, S> assertCount(int expected) {
        List<StateWrite<E, S>> writes = writes();
        if (writes.size() != expected) {
            Checks.fail(RootView.STATE_WRITES.context(), FixedProperty.COUNT, expected, writes.size());
        }
        return this;
    }

    @Override
    public void accept(@NonNull E entity, @NonNull S requested) {
        int ordinal;
        synchronized (entry) {
            ordinal = ++entered;
            recorded.put(ordinal, new StateWrite<>(entity, requested, WriteStatus.RUNNING, Optional.empty()));
        }
        RuntimeException armed = failures.get(ordinal);
        WriteStatus status = WriteStatus.THREW;
        RuntimeException thrown = null;
        try {
            if (armed != null) {
                throw armed;
            }
            delegate.accept(entity, requested);
            status = WriteStatus.RETURNED;
        } catch (RuntimeException failure) {
            thrown = failure;
            throw failure;
        } finally {
            recorded.put(ordinal, new StateWrite<>(entity, requested, status, Optional.ofNullable(thrown)));
        }
    }
}
