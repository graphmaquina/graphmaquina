package io.github.graphmaquina.test;

import io.github.graphmaquina.error.AfterCommitException;
import io.github.graphmaquina.error.CallFailedException;
import io.github.graphmaquina.error.CascadeException;
import io.github.graphmaquina.error.CommitFailedException;
import io.github.graphmaquina.error.InvalidGraphException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.test.internal.Checks;
import io.github.graphmaquina.test.internal.RootView;
import lombok.NonNull;

/**
 * Chainable assertion over a throwable the engine raised, and the entry point to the views that know what each kind
 * of failure carries. Four narrowing methods keep the phases of a call apart: an abort discarded the unit of work and
 * nothing moved, a commit failure wrote none or part of the states, and an after-commit failure came from a hook with
 * nothing rolled back. {@link #isCallFailure()} reads any of them through what they share instead, and
 * {@link #isInvalidGraph()} narrows to a graph the DSL refused to build, which is not a call failure. A subject of
 * the wrong kind — or no subject at all — fails there, so a narrowed view always has one.
 */
public final class TransitionFailureAssert extends BaseFailureAssert<TransitionFailureAssert> {

    /** What an operation or a stage that has to fail is expected to end with. */
    static final String EXCEPTION_TEXT = "an exception";

    private TransitionFailureAssert(Throwable actual) {
        super(RootView.FAILURE.context(), actual);
    }

    public static TransitionFailureAssert assertThat(Throwable actual) {
        return new TransitionFailureAssert(actual);
    }

    /**
     * Runs {@code operation} and returns the exception it threw. It asserts nothing about that exception and
     * catches no {@link Error}, so an {@link AssertionError} raised inside the body — by another assertion, or
     * by the test itself — propagates untouched rather than being reported as the operation's failure. A body
     * that completes normally is the one thing it does report, as a {@link GraphAssertionError}. An
     * {@link InterruptedException} is returned like any other exception, with the thread's interrupt status
     * set again.
     */
    public static Throwable captureFailure(@NonNull ThrowingRunnable operation) {
        try {
            operation.run();
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return failure;
        }
        throw new GraphAssertionError(
                RootView.OPERATION.context(), FixedProperty.FAILURE, EXCEPTION_TEXT, "completed normally");
    }

    @Override
    protected TransitionFailureAssert self() {
        return this;
    }

    /**
     * Any abort, including the aggregate a COLLECT cascade raises: {@link CascadeException} is itself a
     * {@link TransitionAbortedException}, and narrowing here does not contradict that hierarchy.
     */
    public AbortAssert isAbort() {
        return new AbortAssert(RootView.ABORT.context(), narrow(TransitionAbortedException.class));
    }

    /** The aggregate a COLLECT cascade raises, narrowed to the {@link CascadeException} it is. */
    public CascadeAbortAssert isCascadeAbort() {
        return new CascadeAbortAssert(RootView.CASCADE_ABORT.context(), narrow(CascadeException.class));
    }

    /** A commit that stopped in phase COMMIT, narrowed to the {@link CommitFailedException} it is. */
    public CommitFailureAssert isCommitFailure() {
        return new CommitFailureAssert(RootView.COMMIT_FAILURE.context(), narrow(CommitFailedException.class));
    }

    /** A hook that threw after the states were written, narrowed to the {@link AfterCommitException} it is. */
    public AfterCommitAssert isAfterCommit() {
        return new AfterCommitAssert(RootView.AFTER_COMMIT_FAILURE.context(), narrow(AfterCommitException.class));
    }

    /** Any failure of a call, read through what every kind shares: phase, states written, call, journal and flow. */
    public CallFailureAssert isCallFailure() {
        return new CallFailureAssert(RootView.CALL_FAILURE.context(), narrow(CallFailedException.class));
    }

    /**
     * A graph the DSL refused to build, read from here by its problem codes. This is the typed route for a
     * subject held as a {@link Throwable} — what {@link #captureFailure} returns — where overload selection
     * would otherwise send a consumer to a cast and a {@link ClassCastException} rather than to an
     * inspectable failure.
     */
    public InvalidGraphAssert isInvalidGraph() {
        return InvalidGraphAssert.assertThat(narrow(InvalidGraphException.class));
    }

    private <T extends Throwable> T narrow(Class<T> kind) {
        Throwable failure = Checks.subject(context, FixedProperty.TYPE, kind, actual);
        if (!kind.isInstance(failure)) {
            Checks.fail(context, FixedProperty.TYPE, kind, failure);
        }
        return kind.cast(failure);
    }
}
