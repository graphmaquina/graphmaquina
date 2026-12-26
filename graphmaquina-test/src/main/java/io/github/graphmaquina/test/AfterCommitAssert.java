package io.github.graphmaquina.test;

import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.TransitionRecord;
import io.github.graphmaquina.error.AfterCommitException;
import io.github.graphmaquina.name.HookName;
import io.github.graphmaquina.test.internal.Checks;
import java.util.Optional;
import lombok.NonNull;

/**
 * Chainable assertion over an {@link AfterCommitException}: an after-commit hook threw, and nothing is rolled back:
 * every state of the call was written. A hook runs only for a committed hop, so
 * {@link #at(MachineKey, Object, Enum, Enum, Enum)} names a hop that really happened, {@link #records()} every
 * hop the call committed, and {@link #starts()} every sub-machine it started.
 */
public final class AfterCommitAssert extends BaseCallFailureAssert<AfterCommitAssert> {

    private final AfterCommitException failure;

    AfterCommitAssert(ViewContext context, AfterCommitException failure) {
        super(context, failure);
        this.failure = failure;
    }

    @Override
    protected AfterCommitAssert self() {
        return this;
    }

    public AfterCommitAssert hasHookNamed(@NonNull HookName expected) {
        Checks.equal(context, FixedProperty.HOOK, expected, failure.hook());
        return this;
    }

    /** The committed hop the failing hook ran for. The entity is matched by reference. */
    public <E, S extends Enum<S>, T extends Enum<T>> AfterCommitAssert at(@NonNull MachineKey<E, S, T> key,
            @NonNull E entity, @NonNull S from, @NonNull T transition, @NonNull S to) {
        TransitionRecord<?, ?, ?> hop = failure.hop();
        Checks.equal(context, FixedProperty.KEY, key, hop.key());
        Checks.same(context, FixedProperty.ENTITY, entity, hop.entity());
        Checks.equal(context, FixedProperty.FROM, from, hop.from());
        Checks.equal(context, FixedProperty.TRANSITION, transition, hop.transition());
        Checks.equal(context, FixedProperty.TO, to, hop.to());
        return this;
    }

    /** Every hop the call committed, in log order. */
    public TransitionRecordsAssert records() {
        return new TransitionRecordsAssert(context.part(ViewPart.RECORDS), Optional.of(failure.records()));
    }

    /** Every sub-machine the call started, in log order; a start runs no hook. */
    public StartsAssert starts() {
        return new StartsAssert(context.part(ViewPart.STARTS), Optional.of(failure.starts()));
    }
}
