package io.github.graphmaquina.test;

import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.MachineCall;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.error.CallFailedException;
import io.github.graphmaquina.test.internal.Checks;
import java.util.Optional;
import lombok.NonNull;

/**
 * Expectations every failure of a call shares, whatever its kind: where the call was, how far it got in writing
 * states, which call it was, which actions ran and what the call left in its flow. They read the values the failure
 * carries and never its message.
 *
 * @param <SELF> the concrete view returned by every expectation
 */
public abstract class BaseCallFailureAssert<SELF extends BaseCallFailureAssert<SELF>>
        extends BaseFailureAssert<SELF> {

    private final CallFailedException failure;

    BaseCallFailureAssert(ViewContext context, CallFailedException failure) {
        super(context, failure);
        this.failure = failure;
    }

    /** The phase the failure reports, which is where the call was when it failed. */
    public SELF hasPhase(@NonNull CallPhase expected) {
        Checks.equal(context, FixedProperty.PHASE, expected, failure.phase());
        return self();
    }

    /** How far the failure reports the call got in writing states through the setters. */
    public SELF hasStatesWritten(@NonNull StatesWritten expected) {
        Checks.equal(context, FixedProperty.STATES_WRITTEN, expected, failure.statesWritten());
        return self();
    }

    /** Compared by reference: the call is the instance that the call's observers, if any, were notified with. */
    public SELF hasCallSameAs(@NonNull MachineCall expected) {
        Checks.same(context, FixedProperty.CALL, expected, failure.call());
        return self();
    }

    /** The actions that ran in the call, in order, each with its final status; they survive the failure. */
    public JournalAssert journal() {
        return new JournalAssert(context.part(ViewPart.JOURNAL), failure.journal());
    }

    /**
     * The flow of the failed call, as {@link CallFailedException#flow()} describes it: what the call's steps and hooks
     * left there up to the failure, its root entity and, when its root machine records it, its trail. A failed call
     * that wrote nothing to its flow and records no trail hands out
     * {@link io.github.graphmaquina.api.FlowView#empty()}, which holds no entity, and so does a failure of the call
     * nested in the one it threw, such as an element of a cascade abort.
     */
    public FlowAssert flow() {
        return new FlowAssert(context.part(ViewPart.FLOW), Optional.of(failure.flow()));
    }
}
