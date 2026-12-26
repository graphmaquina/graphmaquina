package io.github.graphmaquina.test;

import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.test.internal.Checks;
import java.util.List;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * The outcomes of one machine and one entity, in the order the recorder observed them, obtained from
 * {@link RecordedTransitionsAssert#forEntity(MachineKey, Object)}. Selection has already happened, so
 * the list is never null here and a missing call is reported as a size or index expectation rather
 * than as an out-of-bounds crash.
 *
 * @param <E> entity type of the machine
 * @param <S> state enum of the machine
 * @param <T> transition identifier enum of the machine
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class OutcomeSequenceAssert<E, S extends Enum<S>, T extends Enum<T>> {

    private final ViewContext context;
    private final List<Outcome<E, S, T>> actual;

    public OutcomeSequenceAssert<E, S, T> hasSize(int expected) {
        Checks.equal(context, FixedProperty.SIZE, expected, actual.size());
        return this;
    }

    /** The one completed call about this entity; a selection of any other size fails rather than picking the first. */
    public OutcomeAssert<E, S, T> single() {
        Checks.equal(context, FixedProperty.SIZE, 1, actual.size());
        return atIndex(0);
    }

    public OutcomeAssert<E, S, T> atIndex(int index) {
        return new OutcomeAssert<>(context.at(index), Checks.elementAt(context, actual, index));
    }
}
