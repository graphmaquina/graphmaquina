package io.github.graphmaquina.test;

import io.github.graphmaquina.api.AutomaticStep;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.test.internal.Checks;
import java.util.List;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * The automatic steps of one machine and one entity, in the order the engine ran them, obtained from
 * {@link AutomaticStepsAssert#forEntity(MachineKey, Object)}. Selection has already happened, so the list is never
 * null here and a missing step is reported as a size or index expectation rather than as an out-of-bounds crash. The
 * key travels with the view because an attempt's outcome is published untyped and is narrowed only when it is read.
 *
 * @param <E> entity type of the machine
 * @param <S> state enum of the machine
 * @param <T> transition identifier enum of the machine
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class TypedAutomaticStepsAssert<E, S extends Enum<S>, T extends Enum<T>> {

    private final ViewContext context;
    private final MachineKey<E, S, T> key;
    private final List<AutomaticStep> actual;

    public TypedAutomaticStepsAssert<E, S, T> hasSize(int expected) {
        Checks.equal(context, FixedProperty.SIZE, expected, actual.size());
        return this;
    }

    /** The one step of this entity; a selection of any other size fails rather than picking the first. */
    public AutomaticStepAssert<E, S, T> single() {
        Checks.equal(context, FixedProperty.SIZE, 1, actual.size());
        return atIndex(0);
    }

    public AutomaticStepAssert<E, S, T> atIndex(int index) {
        return new AutomaticStepAssert<>(context.at(index), key, Checks.elementAt(context, actual, index));
    }
}
