package consumer;

import static consumer.GraphAssertionErrors.assertFailure;
import static io.github.graphmaquina.test.fixtures.CallbackNames.AUDIT_HOOK;
import static io.github.graphmaquina.test.fixtures.CallbackNames.FLIP_ACTION;
import static io.github.graphmaquina.test.fixtures.CallbackNames.PREPARE_ACTION;
import static io.github.graphmaquina.test.fixtures.CallbackNames.UNDECLARED_ACTION;
import static io.github.graphmaquina.test.fixtures.TestDomain.entity;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionRecord;
import io.github.graphmaquina.api.ActionStatus;
import io.github.graphmaquina.api.CallOrigin;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.CallRequest;
import io.github.graphmaquina.api.MachineCall;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.api.TransitionRecord;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.error.AbortDetails;
import io.github.graphmaquina.error.AfterCommitException;
import io.github.graphmaquina.error.CallFailedException;
import io.github.graphmaquina.error.CascadeException;
import io.github.graphmaquina.error.CascadeStep;
import io.github.graphmaquina.error.CommitFailedException;
import io.github.graphmaquina.error.InvalidGraphException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.error.UnhandledFailureException;
import io.github.graphmaquina.name.HookName;
import io.github.graphmaquina.test.AbortAssert;
import io.github.graphmaquina.test.AfterCommitAssert;
import io.github.graphmaquina.test.CallFailureAssert;
import io.github.graphmaquina.test.CascadeAbortAssert;
import io.github.graphmaquina.test.CommitFailureAssert;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.InvalidGraphAssert;
import io.github.graphmaquina.test.JournalAssert;
import io.github.graphmaquina.test.TransitionFailureAssert;
import io.github.graphmaquina.test.fixtures.EntityId;
import io.github.graphmaquina.test.fixtures.TestDomain;
import io.github.graphmaquina.test.fixtures.TestDomain.Entity;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Contract of the failure views: which phase of the engine a throwable came from, what that phase carries,
 * and what the capture helper does with a body that never failed. A mismatch is read off the fields of the
 * {@link GraphAssertionError} rather than off its type alone, except in the few cases that only need a check to
 * fail; entities are pinned to identity rather than equality, and every public expectation whose subject can be
 * null gets its own null-subject case. The failures that a real engine and a real graph definition raise are in
 * {@link EngineFailureAssertionsTest}.
 */
class FailureAssertionsTest {

    // --- the premise of this task: the phases are not interchangeable -----------------------------

    @Test
    void afterCommitIsNotAnAbort() {
        Entity entity = entity(State.READY);
        IllegalStateException cause = new IllegalStateException(Reason.AUDIT_DOWN.text());
        AfterCommitException error =
                afterCommit(TestDomain.KEY, entity, State.NEW, Id.PREPARE, State.READY, AUDIT_HOOK, cause);
        TransitionFailureAssert.assertThat(error).isAfterCommit()
                .hasHookNamed(AUDIT_HOOK).hasCauseSameAs(cause);
        assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(error).isAbort());
    }

    @Test
    void missingFailureCannotBeCapturedAsTheHelpersOwnError() {
        assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.captureFailure(() -> { }));
        AssertionError assertion = new AssertionError("from test");
        assertSame(assertion, assertThrows(AssertionError.class,
                () -> TransitionFailureAssert.captureFailure(() -> { throw assertion; })));
    }

    // --- capturing ---------------------------------------------------------------------------------

    @Test
    void captureFailureReturnsTheExceptionWithoutAssertingAnythingAboutIt() {
        IllegalStateException boom = new IllegalStateException(Reason.BOOM.text());
        assertSame(boom, TransitionFailureAssert.captureFailure(() -> { throw boom; }));
    }

    @Test
    void captureFailureRestoresTheInterruptFlagItSwallowed() {
        assertFalse(Thread.currentThread().isInterrupted());
        InterruptedException stopped = new InterruptedException("stopped");
        assertSame(stopped, TransitionFailureAssert.captureFailure(() -> { throw stopped; }));
        assertTrue(Thread.interrupted());
    }

    @Test
    void aBodyThatCompletedNormallyIsReportedWithItsOwnFields() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.captureFailure(() -> { }));
        assertFailure(error, Context.OPERATION, Property.FAILURE, Reported.AN_EXCEPTION, Reported.COMPLETED_NORMALLY);
    }

    @Test
    void aNullOperationIsAnArgumentError() {
        assertThrows(NullPointerException.class, () -> TransitionFailureAssert.captureFailure(null));
    }

    // --- narrowing ---------------------------------------------------------------------------------

    @Test
    void eachNarrowingNamesTheTypeItWanted() {
        CommitFailedException commit =
                new CommitFailedException(CALL, List.of(), List.of(), Reason.NOTHING_WRITTEN.text());
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(commit).isAbort()),
                Context.FAILURE, Property.TYPE, TransitionAbortedException.class, commit);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(commit).isCascadeAbort()),
                Context.FAILURE, Property.TYPE, CascadeException.class, commit);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(commit).isAfterCommit()),
                Context.FAILURE, Property.TYPE, AfterCommitException.class, commit);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(commit).isInvalidGraph()),
                Context.FAILURE, Property.TYPE, InvalidGraphException.class, commit);
        TransitionAbortedException abort = new TransitionAbortedException(CALL, CallPhase.ACTION, details(),
                Reason.REFUSED.text());
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(abort).isCommitFailure()),
                Context.FAILURE, Property.TYPE, CommitFailedException.class, abort);
    }

    /**
     * Narrowing follows Java's own hierarchy instead of contradicting it: every abort subclass, the aggregate
     * included, is an abort, and only the aggregate is a cascade abort.
     */
    @Test
    void everyAbortSubclassIsAnAbortAndOnlyTheAggregateIsACascade() {
        TransitionAbortedException plain = new TransitionAbortedException(CALL, CallPhase.ACTION, details(),
                Reason.REFUSED.text());
        UnhandledFailureException unhandled =
                new UnhandledFailureException(CALL, details(), Reason.CHANGE_OF_MIND.text());
        CascadeException aggregate = new CascadeException(CALL, details(), List.of(plain));
        TransitionFailureAssert.assertThat(plain).isAbort().hasActionNamed(PREPARE_ACTION);
        TransitionFailureAssert.assertThat(unhandled).isAbort().hasActionNamed(PREPARE_ACTION);
        TransitionFailureAssert.assertThat(aggregate).isAbort().hasActionNamed(PREPARE_ACTION);
        TransitionFailureAssert.assertThat(aggregate).isCascadeAbort().hasErrorCount(1);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(unhandled).isCascadeAbort()),
                Context.FAILURE, Property.TYPE, CascadeException.class, unhandled);
    }

    // --- the cause, shared by every failure view ----------------------------------------------------

    @Test
    void theCauseIsMatchedByTypeSubclassesIncluded() {
        IllegalStateException cause = new IllegalStateException(Reason.AUDIT_DOWN.text());
        AfterCommitAssert view = TransitionFailureAssert.assertThat(
                afterCommit(TestDomain.KEY, entity(State.READY), State.NEW, Id.PREPARE, State.READY,
                        AUDIT_HOOK, cause)).isAfterCommit();
        assertSame(view, view.hasCause(IllegalStateException.class));
        assertSame(view, view.hasCause(RuntimeException.class));
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasCause(NumberFormatException.class)),
                Context.AFTER_COMMIT_FAILURE, Property.CAUSE, NumberFormatException.class, cause);
    }

    @Test
    void theCauseIsMatchedByReferenceNotByEquality() {
        EqualCause cause = new EqualCause(Reason.BOOM.text());
        EqualCause twin = new EqualCause(Reason.BOOM.text());
        assertEquals(cause, twin);
        assertNotSame(cause, twin);
        AbortAssert view = TransitionFailureAssert.assertThat(
                new TransitionAbortedException(CALL, CallPhase.ACTION, details(), Reason.REFUSED.text(),
                        cause)).isAbort();
        assertSame(view, view.hasCauseSameAs(cause));
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasCauseSameAs(twin)),
                Context.ABORT, Property.CAUSE, twin, cause);
    }

    @Test
    void aFailureWithoutACauseSatisfiesOnlyHasNoCause() {
        AbortAssert without = TransitionFailureAssert.assertThat(
                new TransitionAbortedException(CALL, CallPhase.ACTION, details(), Reason.REFUSED.text())).isAbort();
        assertSame(without, without.hasNoCause());
        assertFailure(assertThrows(GraphAssertionError.class, () -> without.hasCause(RuntimeException.class)),
                Context.ABORT, Property.CAUSE, RuntimeException.class, null);
        IllegalStateException cause = new IllegalStateException(Reason.BOOM.text());
        assertFailure(assertThrows(GraphAssertionError.class, () -> without.hasCauseSameAs(cause)),
                Context.ABORT, Property.CAUSE, cause, null);
        AbortAssert with = TransitionFailureAssert.assertThat(
                new TransitionAbortedException(CALL, CallPhase.ACTION, details(), Reason.REFUSED.text(),
                        cause)).isAbort();
        assertFailure(assertThrows(GraphAssertionError.class, with::hasNoCause),
                Context.ABORT, Property.CAUSE, Reported.NO_CAUSE, cause);
    }

    // --- the abort ---------------------------------------------------------------------------------

    @Test
    void atComparesEveryFieldAndSelectsTheEntityByReference() {
        Other entity = new Other(EntityId.STRANGER.text());
        Other twin = new Other(EntityId.STRANGER.text());
        assertEquals(entity, twin);
        assertNotSame(entity, twin);
        AbortAssert view = TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL, CallPhase.ACTION,
                new AbortDetails(OTHERS, entity, Optional.of(Flag.OFF), Optional.of(Switch.FLIP),
                        Optional.of(Flag.ON), Optional.of(FLIP_ACTION), List.of(), List.of()),
                        Reason.REFUSED.text())).isAbort();
        assertSame(view, view.at(OTHERS, entity, Flag.OFF, Switch.FLIP, Flag.ON));
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> view.at(TestDomain.KEY, entity(State.NEW), State.NEW, Id.PREPARE, State.READY)),
                Context.ABORT, Property.KEY, TestDomain.KEY, OTHERS);
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> view.at(OTHERS, twin, Flag.OFF, Switch.FLIP, Flag.ON)),
                Context.ABORT, Property.ENTITY, twin, entity);
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> view.at(OTHERS, entity, Flag.ON, Switch.FLIP, Flag.ON)),
                Context.ABORT, Property.FROM, Optional.of(Flag.ON), Optional.of(Flag.OFF));
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> view.at(OTHERS, entity, Flag.OFF, Switch.TOGGLE, Flag.ON)),
                Context.ABORT, Property.TRANSITION, Optional.of(Switch.TOGGLE), Optional.of(Switch.FLIP));
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> view.at(OTHERS, entity, Flag.OFF, Switch.FLIP, Flag.OFF)),
                Context.ABORT, Property.TO, Optional.of(Flag.OFF), Optional.of(Flag.ON));
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> view.atUnresolved(OTHERS, entity, Flag.OFF, Switch.FLIP)),
                Context.ABORT, Property.TO, Optional.empty(), Optional.of(Flag.ON));
    }

    /** An abort raised before an edge was resolved reports the identifier and no destination at all. */
    @Test
    void anAbortBeforeAnyEdgeWasResolvedReportsNoDestination() {
        Other entity = new Other(EntityId.STRANGER.text());
        AbortAssert view = TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL, CallPhase.ACTION,
                new AbortDetails(OTHERS, entity, Optional.of(Flag.OFF), Optional.of(Switch.FLIP), Optional.empty(),
                        Optional.empty(), List.of(), List.of()), Reason.NO_EDGE.text())).isAbort();
        assertSame(view, view.atUnresolved(OTHERS, entity, Flag.OFF, Switch.FLIP));
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> view.atUnresolved(OTHERS, entity, Flag.OFF, Switch.TOGGLE)),
                Context.ABORT, Property.TRANSITION, Optional.of(Switch.TOGGLE), Optional.of(Switch.FLIP));
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> view.at(OTHERS, entity, Flag.OFF, Switch.FLIP, Flag.ON)),
                Context.ABORT, Property.TO, Optional.of(Flag.ON), Optional.empty());
    }

    @Test
    void anAbortBeforeAnyEdgeWasResolvedIsLocatedByItsMachineAndByItsEntityByReference() {
        Other entity = new Other(EntityId.STRANGER.text());
        Other twin = new Other(EntityId.STRANGER.text());
        AbortAssert view = TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL, CallPhase.ACTION,
                new AbortDetails(OTHERS, entity, Optional.of(Flag.OFF), Optional.of(Switch.FLIP), Optional.empty(),
                        Optional.empty(), List.of(), List.of()), Reason.NO_EDGE.text())).isAbort();
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> view.atUnresolved(TestDomain.KEY, entity(State.NEW), State.NEW, Id.PREPARE)),
                Context.ABORT, Property.KEY, TestDomain.KEY, OTHERS);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> view.atUnresolved(OTHERS, twin, Flag.OFF, Switch.FLIP)),
                Context.ABORT, Property.ENTITY, twin, entity);
    }

    /**
     * An abort can be raised before any identifier was read, so that it names neither an identifier nor a
     * destination. {@code at} and {@code atUnresolved} both compare the identifier, which is why
     * {@code atUnread} exists: it locates such an abort by machine, entity and origin and requires the rest absent.
     */
    @Test
    void anAbortBeforeAnyIdentifierWasReadIsLocatedByMachineEntityAndOrigin() {
        Other entity = new Other(EntityId.STRANGER.text());
        Other twin = new Other(EntityId.STRANGER.text());
        AbortAssert view = TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL, CallPhase.ACTION,
                new AbortDetails(OTHERS, entity, Optional.of(Flag.OFF), Optional.empty(), Optional.empty(),
                        Optional.empty(), List.of(), List.of()), Reason.CHAIN_TOO_LONG.text())).isAbort();
        assertSame(view, view.atUnread(OTHERS, entity, Flag.OFF));
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> view.atUnread(TestDomain.KEY, entity(State.NEW), State.NEW)),
                Context.ABORT, Property.KEY, TestDomain.KEY, OTHERS);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.atUnread(OTHERS, twin, Flag.OFF)),
                Context.ABORT, Property.ENTITY, twin, entity);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.atUnread(OTHERS, entity, Flag.ON)),
                Context.ABORT, Property.FROM, Optional.of(Flag.ON), Optional.of(Flag.OFF));
    }

    /** {@code atUnread} requires both the identifier and the destination absent, so a destination alone fails it. */
    @Test
    void anAbortThatNamesADestinationWasNotRaisedBeforeAnyIdentifierWasRead() {
        Other entity = new Other(EntityId.STRANGER.text());
        AbortAssert view = TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL, CallPhase.ACTION,
                new AbortDetails(OTHERS, entity, Optional.of(Flag.OFF), Optional.empty(), Optional.of(Flag.ON),
                        Optional.empty(), List.of(), List.of()), Reason.REFUSED.text())).isAbort();
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.atUnread(OTHERS, entity, Flag.OFF)),
                Context.ABORT, Property.TO, Optional.empty(), Optional.of(Flag.ON));
    }

    @Test
    void anAbortBeforeTheStateWasReadIsLocatedWithoutAState() {
        Entity entity = entity(State.NEW);
        AbortAssert executed = TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL,
                CallPhase.RESOLVE, new AbortDetails(TestDomain.KEY, entity, Optional.empty(), Optional.of(Id.PREPARE),
                        Optional.empty(), Optional.empty(), List.of(), List.of()), Reason.ENTITY_READ_THREW.text()))
                .isAbort();
        assertSame(executed, executed.atUnreadState(TestDomain.KEY, entity, Id.PREPARE));
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> executed.atUnreadState(TestDomain.KEY, entity, Id.FINISH)),
                Context.ABORT, Property.TRANSITION, Optional.of(Id.FINISH), Optional.of(Id.PREPARE));
        assertFailure(assertThrows(GraphAssertionError.class, () -> executed.atUnreadState(TestDomain.KEY, entity)),
                Context.ABORT, Property.TRANSITION, Optional.empty(), Optional.of(Id.PREPARE));
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> executed.atUnresolved(TestDomain.KEY, entity, State.NEW, Id.PREPARE)),
                Context.ABORT, Property.FROM, Optional.of(State.NEW), Optional.empty());
        AbortAssert resolved = TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL, CallPhase.ACTION,
                new AbortDetails(TestDomain.KEY, entity, Optional.of(State.NEW), Optional.of(Id.PREPARE),
                        Optional.of(State.READY), Optional.empty(), List.of(), List.of()),
                        Reason.REFUSED.text())).isAbort();
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> resolved.atUnreadState(TestDomain.KEY, entity, Id.PREPARE)),
                Context.ABORT, Property.FROM, Optional.empty(), Optional.of(State.NEW));
        Entity twin = entity(State.NEW);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> executed.atUnreadState(OTHERS, new Other(EntityId.STRANGER.text()), Switch.FLIP)),
                Context.ABORT, Property.KEY, OTHERS, TestDomain.KEY);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> executed.atUnreadState(TestDomain.KEY, twin, Id.PREPARE)),
                Context.ABORT, Property.ENTITY, twin, entity);
        AbortAssert withDestination = TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL,
                CallPhase.RESOLVE, new AbortDetails(TestDomain.KEY, entity, Optional.empty(), Optional.of(Id.PREPARE),
                        Optional.of(State.READY), Optional.empty(), List.of(), List.of()),
                        Reason.REFUSED.text())).isAbort();
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> withDestination.atUnreadState(TestDomain.KEY, entity, Id.PREPARE)),
                Context.ABORT, Property.TO, Optional.empty(), Optional.of(State.READY));
        assertThrows(NullPointerException.class, () -> executed.atUnreadState(null, entity, Id.PREPARE));
        assertThrows(NullPointerException.class, () -> executed.atUnreadState(TestDomain.KEY, null, Id.PREPARE));
        assertThrows(NullPointerException.class, () -> executed.atUnreadState(TestDomain.KEY, entity, null));
    }

    /** A reevaluation that could not read its entity's state reports neither a state nor an identifier. */
    @Test
    void aReevaluationAbortBeforeTheStateWasReadIsLocatedWithoutAnIdentifier() {
        Entity entity = entity(State.NEW);
        AbortAssert reevaluated = TransitionFailureAssert.assertThat(new TransitionAbortedException(
                new MachineCall(TestDomain.KEY, entity,
                        CallRequest.REEVALUATE, Optional.empty(), CallOrigin.APPLICATION), CallPhase.RESOLVE,
                new AbortDetails(TestDomain.KEY, entity, Optional.empty(), Optional.empty(), Optional.empty(),
                        Optional.empty(), List.of(), List.of()), Reason.ENTITY_READ_THREW.text())).isAbort();
        assertSame(reevaluated, reevaluated.atUnreadState(TestDomain.KEY, entity));
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> reevaluated.atUnreadState(TestDomain.KEY, entity, Id.PREPARE)),
                Context.ABORT, Property.TRANSITION, Optional.of(Id.PREPARE), Optional.empty());
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> reevaluated.atUnread(TestDomain.KEY, entity, State.NEW)),
                Context.ABORT, Property.FROM, Optional.of(State.NEW), Optional.empty());
        Entity twin = entity(State.NEW);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> reevaluated.atUnreadState(OTHERS, new Other(EntityId.STRANGER.text()))),
                Context.ABORT, Property.KEY, OTHERS, TestDomain.KEY);
        assertFailure(assertThrows(GraphAssertionError.class, () -> reevaluated.atUnreadState(TestDomain.KEY, twin)),
                Context.ABORT, Property.ENTITY, twin, entity);
        AbortAssert withState = TransitionFailureAssert.assertThat(new TransitionAbortedException(
                new MachineCall(TestDomain.KEY, entity,
                        CallRequest.REEVALUATE, Optional.empty(), CallOrigin.APPLICATION), CallPhase.RESOLVE,
                new AbortDetails(TestDomain.KEY, entity, Optional.of(State.NEW), Optional.empty(), Optional.empty(),
                        Optional.empty(), List.of(), List.of()), Reason.REFUSED.text())).isAbort();
        assertFailure(assertThrows(GraphAssertionError.class, () -> withState.atUnreadState(TestDomain.KEY, entity)),
                Context.ABORT, Property.FROM, Optional.empty(), Optional.of(State.NEW));
        AbortAssert withDestination = TransitionFailureAssert.assertThat(new TransitionAbortedException(
                new MachineCall(TestDomain.KEY, entity,
                        CallRequest.REEVALUATE, Optional.empty(), CallOrigin.APPLICATION), CallPhase.RESOLVE,
                new AbortDetails(TestDomain.KEY, entity, Optional.empty(), Optional.empty(),
                        Optional.of(State.READY), Optional.empty(), List.of(), List.of()),
                        Reason.REFUSED.text())).isAbort();
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> withDestination.atUnreadState(TestDomain.KEY, entity)),
                Context.ABORT, Property.TO, Optional.empty(), Optional.of(State.READY));
        assertThrows(NullPointerException.class, () -> reevaluated.atUnreadState(null, entity));
        assertThrows(NullPointerException.class, () -> reevaluated.atUnreadState(TestDomain.KEY, null));
    }

    @Test
    void anAbortThatReadAnIdentifierIsNotOneThatReadNone() {
        Other entity = new Other(EntityId.STRANGER.text());
        AbortAssert resolved = TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL, CallPhase.ACTION,
                new AbortDetails(OTHERS, entity, Optional.of(Flag.OFF), Optional.of(Switch.FLIP), Optional.of(Flag.ON),
                        Optional.empty(), List.of(), List.of()), Reason.REFUSED.text())).isAbort();
        assertFailure(assertThrows(GraphAssertionError.class, () -> resolved.atUnread(OTHERS, entity, Flag.OFF)),
                Context.ABORT, Property.TRANSITION, Optional.empty(), Optional.of(Switch.FLIP));
        AbortAssert unresolved = TransitionFailureAssert.assertThat(
                new TransitionAbortedException(CALL, CallPhase.ACTION,
                        new AbortDetails(OTHERS, entity, Optional.of(Flag.OFF), Optional.of(Switch.FLIP),
                                Optional.empty(), Optional.empty(), List.of(), List.of()),
                        Reason.NO_EDGE.text())).isAbort();
        assertFailure(assertThrows(GraphAssertionError.class, () -> unresolved.atUnread(OTHERS, entity, Flag.OFF)),
                Context.ABORT, Property.TRANSITION, Optional.empty(), Optional.of(Switch.FLIP));
    }

    @Test
    void aNullRequiredArgumentOfAtUnreadIsAnArgumentError() {
        Other entity = new Other(EntityId.STRANGER.text());
        AbortAssert view = TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL, CallPhase.ACTION,
                new AbortDetails(OTHERS, entity, Optional.of(Flag.OFF), Optional.empty(), Optional.empty(),
                        Optional.empty(), List.of(), List.of()), Reason.CHAIN_TOO_LONG.text())).isAbort();
        assertThrows(NullPointerException.class, () -> view.atUnread(null, entity, Flag.OFF));
        assertThrows(NullPointerException.class, () -> view.atUnread(OTHERS, null, Flag.OFF));
        assertThrows(NullPointerException.class, () -> view.atUnread(OTHERS, entity, null));
    }

    @Test
    void aKeyThatEqualsTheFailuresKeyMatchesEvenAsAFreshInstance() {
        Other entity = new Other(EntityId.STRANGER.text());
        MachineKey<Other, Flag, Switch> sameValue = MachineKey.of(Other.class, Flag.class, Switch.class);
        assertEquals(OTHERS, sameValue);
        assertNotSame(OTHERS, sameValue);
        TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL, CallPhase.ACTION,
                new AbortDetails(OTHERS, entity, Optional.of(Flag.OFF), Optional.of(Switch.FLIP), Optional.of(Flag.ON),
                        Optional.empty(), List.of(), List.of()),
                Reason.REFUSED.text())).isAbort().at(sameValue, entity, Flag.OFF, Switch.FLIP, Flag.ON);
        TransitionFailureAssert.assertThat(
                afterCommit(OTHERS, entity, Flag.OFF, Switch.FLIP, Flag.ON, AUDIT_HOOK,
                        new IllegalStateException(Reason.AUDIT_DOWN.text()))).isAfterCommit()
                .at(sameValue, entity, Flag.OFF, Switch.FLIP, Flag.ON);
    }

    @Test
    void anAbortNamesTheActionThatWasRunningOrNoneAtAll() {
        AbortAssert named = TransitionFailureAssert.assertThat(
                new TransitionAbortedException(CALL, CallPhase.ACTION, details(), Reason.REFUSED.text())).isAbort();
        assertSame(named, named.hasActionNamed(PREPARE_ACTION));
        assertFailure(assertThrows(GraphAssertionError.class, () -> named.hasActionNamed(UNDECLARED_ACTION)),
                Context.ABORT, Property.ACTION, Optional.of(UNDECLARED_ACTION), Optional.of(PREPARE_ACTION));
        assertFailure(assertThrows(GraphAssertionError.class, named::hasNoAction),
                Context.ABORT, Property.ACTION, Optional.empty(), Optional.of(PREPARE_ACTION));
        AbortAssert anonymous = TransitionFailureAssert.assertThat(
                new TransitionAbortedException(CALL, CallPhase.ACTION,
                        new AbortDetails(TestDomain.KEY, entity(State.NEW), Optional.of(State.NEW),
                                Optional.of(Id.PREPARE), Optional.of(State.READY), Optional.empty(),
                                List.of(), List.of()), Reason.REFUSED.text())).isAbort();
        assertSame(anonymous, anonymous.hasNoAction());
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> anonymous.hasActionNamed(PREPARE_ACTION)),
                Context.ABORT, Property.ACTION, Optional.of(PREPARE_ACTION), Optional.empty());
    }

    @Test
    void theCascadePathIsComparedStepByStepAndPrintedInTheFailure() {
        CascadeStep first = new CascadeStep(TestDomain.KEY, Optional.of(EntityId.PARCEL.text()));
        CascadeStep second = new CascadeStep(OTHERS, Optional.empty());
        AbortAssert view = TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL, CallPhase.ACTION,
                new AbortDetails(TestDomain.KEY, entity(State.NEW), Optional.of(State.NEW),
                        Optional.of(Id.PREPARE), Optional.of(State.READY), Optional.empty(),
                        List.of(first, second), List.of()), Reason.REFUSED.text())).isAbort();
        assertSame(view, view.hasCascadePathExactly(List.of(first, second)));
        GraphAssertionError swapped = assertThrows(GraphAssertionError.class,
                () -> view.hasCascadePathExactly(List.of(second, first)));
        assertFailure(swapped, Context.ABORT, Property.CASCADE_PATH, List.of(second, first), List.of(first, second));
        assertEquals("abort: cascade path expected <[Other/Flag, Entity/State#p1]>"
                + " but was <[Entity/State#p1, Other/Flag]>", swapped.getMessage());
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasCascadePathExactly(List.of(first))),
                Context.ABORT, Property.CASCADE_PATH, List.of(first), List.of(first, second));
        CascadeStep otherIdentity = new CascadeStep(TestDomain.KEY, Optional.of(EntityId.OTHER_PARCEL.text()));
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> view.hasCascadePathExactly(List.of(otherIdentity, second))),
                Context.ABORT, Property.CASCADE_PATH, List.of(otherIdentity, second), List.of(first, second));
    }

    @Test
    void anAbortHandsItsJournalToTheJournalView() {
        Entity entity = entity(State.NEW);
        ActionRecord ran = new ActionRecord(TestDomain.KEY, entity, State.NEW, Id.PREPARE, State.READY,
                PREPARE_ACTION, 0, ActionStatus.THREW);
        JournalAssert journal = TransitionFailureAssert.assertThat(
                new TransitionAbortedException(CALL, CallPhase.ACTION,
                        new AbortDetails(TestDomain.KEY, entity, Optional.of(State.NEW), Optional.of(Id.PREPARE),
                                Optional.of(State.READY), Optional.of(PREPARE_ACTION), List.of(),
                                List.of(ran)),
                        Reason.REFUSED.text())).isAbort().journal();
        journal.hasSize(1).hasActionsExactly(PREPARE_ACTION).hasStatusesExactly(ActionStatus.THREW);
    }

    /**
     * A journal says which failure it was read from. The aggregate's own journal and the journal of one of
     * its collected elements are different lists, and a failure over either must not read the same.
     */
    @Test
    void aJournalNamesTheFailureItWasReadFrom() {
        Entity entity = entity(State.NEW);
        ActionRecord ran = new ActionRecord(TestDomain.KEY, entity, State.NEW, Id.PREPARE, State.READY,
                PREPARE_ACTION, 0, ActionStatus.THREW);
        AbortDetails withJournal = new AbortDetails(TestDomain.KEY, entity, Optional.of(State.NEW),
                Optional.of(Id.PREPARE), Optional.of(State.READY), Optional.of(PREPARE_ACTION), List.of(),
                List.of(ran));
        AbortAssert abort = TransitionFailureAssert.assertThat(
                new TransitionAbortedException(CALL, CallPhase.ACTION, withJournal, Reason.REFUSED.text())).isAbort();
        assertFailure(assertThrows(GraphAssertionError.class, () -> abort.journal().hasSize(2)),
                Context.ABORT.then(Part.JOURNAL), Property.SIZE, 2, 1);
        CascadeAbortAssert cascade = TransitionFailureAssert.assertThat(
                new CascadeException(CALL, withJournal,
                        List.of(elementAbort(new Other(EntityId.ELEMENT.text()))))).isCascadeAbort();
        assertFailure(assertThrows(GraphAssertionError.class, () -> cascade.journal().hasSize(2)),
                Context.CASCADE_ABORT.then(Part.JOURNAL), Property.SIZE, 2, 1);
        assertFailure(assertThrows(GraphAssertionError.class, () -> cascade.error(0).journal().hasSize(2)),
                Context.CASCADE_ABORT.at(0).then(Part.JOURNAL), Property.SIZE, 2, 0);
    }

    // --- what every failure of a call shares -------------------------------------------------------

    @Test
    void anyCallFailureIsReadByItsPhaseItsStatesWrittenItsCallAndItsJournal() {
        Entity entity = entity(State.NEW);
        ActionRecord ran = new ActionRecord(TestDomain.KEY, entity, State.NEW, Id.PREPARE, State.READY,
                PREPARE_ACTION, 0,
                ActionStatus.OK);
        CommitFailedException commit = new CommitFailedException(CALL, List.of(ran), List.of(entity),
                Reason.STATE_MOVED.text());
        CallFailureAssert view = TransitionFailureAssert.assertThat(commit).isCallFailure();
        assertSame(view, view.hasPhase(CallPhase.COMMIT).hasStatesWritten(StatesWritten.NONE).hasCallSameAs(CALL));
        view.journal().hasActionsExactly(PREPARE_ACTION).hasStatusesExactly(ActionStatus.OK);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasPhase(CallPhase.HOOK)),
                Context.CALL_FAILURE, Property.PHASE, CallPhase.HOOK, CallPhase.COMMIT);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasStatesWritten(StatesWritten.PARTIAL)),
                Context.CALL_FAILURE, Property.STATES_WRITTEN, StatesWritten.PARTIAL, StatesWritten.NONE);
        MachineCall other = new MachineCall(TestDomain.KEY, entity,
                CallRequest.EXECUTE, Optional.of(Id.PREPARE), CallOrigin.APPLICATION);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasCallSameAs(other)),
                Context.CALL_FAILURE, Property.CALL, other, CALL);
        assertThrows(NullPointerException.class, () -> view.hasPhase(null));
        assertThrows(NullPointerException.class, () -> view.hasStatesWritten(null));
        assertThrows(NullPointerException.class, () -> view.hasCallSameAs(null));
    }

    @Test
    void everyNarrowedViewOfACallFailureSharesThoseExpectations() {
        TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL, CallPhase.GUARD, details(),
                Reason.REFUSED.text()))
                .isAbort().hasPhase(CallPhase.GUARD).hasStatesWritten(StatesWritten.NONE).hasCallSameAs(CALL);
        TransitionFailureAssert.assertThat(new CascadeException(CALL, details(),
                List.of(elementAbort(new Other(EntityId.ELEMENT.text())))))
                .isCascadeAbort().hasPhase(CallPhase.ACTION).hasStatesWritten(StatesWritten.NONE);
        CommitFailedException commitFailed =
                new CommitFailedException(CALL, List.of(), List.of(), new Other(EntityId.FAILED_WRITE.text()),
                List.of(), new IllegalStateException(Reason.SETTER_THREW.text()));
        TransitionFailureAssert.assertThat(commitFailed)
                .isCommitFailure().hasPhase(CallPhase.COMMIT).hasStatesWritten(StatesWritten.PARTIAL);
        TransitionFailureAssert.assertThat(afterCommit(TestDomain.KEY, entity(State.READY), State.NEW,
                        Id.PREPARE, State.READY, AUDIT_HOOK, new IllegalStateException(Reason.AUDIT_DOWN.text())))
                .isAfterCommit().hasPhase(CallPhase.HOOK).hasStatesWritten(StatesWritten.ALL).hasCallSameAs(CALL);
    }

    @Test
    void everyNarrowedViewOfACallFailureReportsAMismatchUnderItsOwnContext() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(new TransitionAbortedException(CALL, CallPhase.ACTION,
                        details(), Reason.REFUSED.text())).isAbort().hasPhase(CallPhase.GUARD)),
                Context.ABORT, Property.PHASE, CallPhase.GUARD, CallPhase.ACTION);
        MachineCall other = new MachineCall(TestDomain.KEY, entity(State.NEW),
                CallRequest.EXECUTE, Optional.of(Id.PREPARE), CallOrigin.APPLICATION);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(new CascadeException(CALL, details(),
                        List.of(elementAbort(new Other(EntityId.ELEMENT.text())))))
                        .isCascadeAbort().hasCallSameAs(other)),
                Context.CASCADE_ABORT, Property.CALL, other, CALL);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(new CommitFailedException(CALL, List.of(), List.of(),
                        new Other(EntityId.FAILED_WRITE.text()), List.of(),
                        new IllegalStateException(Reason.SETTER_THREW.text())))
                        .isCommitFailure().hasCallSameAs(other)),
                Context.COMMIT_FAILURE, Property.CALL, other, CALL);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(afterCommit(TestDomain.KEY, entity(State.READY),
                        State.NEW, Id.PREPARE, State.READY, AUDIT_HOOK,
                        new IllegalStateException(Reason.AUDIT_DOWN.text())))
                        .isAfterCommit().hasStatesWritten(StatesWritten.NONE)),
                Context.AFTER_COMMIT_FAILURE, Property.STATES_WRITTEN, StatesWritten.NONE, StatesWritten.ALL);
        CallFailureAssert callView = TransitionFailureAssert.assertThat(
                new CommitFailedException(CALL, List.of(), List.of(), Reason.NOTHING_WRITTEN.text())).isCallFailure();
        assertFailure(assertThrows(GraphAssertionError.class, () -> callView.journal().hasSize(1)),
                Context.CALL_FAILURE.then(Part.JOURNAL), Property.SIZE, 1, 0);
        CommitFailureAssert commitView = TransitionFailureAssert.assertThat(
                new CommitFailedException(CALL, List.of(), List.of(), Reason.NOTHING_WRITTEN.text())).isCommitFailure();
        assertFailure(assertThrows(GraphAssertionError.class, () -> commitView.journal().hasSize(1)),
                Context.COMMIT_FAILURE.then(Part.JOURNAL), Property.SIZE, 1, 0);
        AfterCommitAssert afterView = TransitionFailureAssert.assertThat(
                afterCommit(TestDomain.KEY, entity(State.READY), State.NEW, Id.PREPARE, State.READY,
                        AUDIT_HOOK, new IllegalStateException(Reason.AUDIT_DOWN.text()))).isAfterCommit();
        assertFailure(assertThrows(GraphAssertionError.class, () -> afterView.journal().hasSize(1)),
                Context.AFTER_COMMIT_FAILURE.then(Part.JOURNAL), Property.SIZE, 1, 0);
    }

    @Test
    void aThrowableThatIsNotACallFailureIsNotReadAsOne() {
        IllegalStateException plain = new IllegalStateException("not a call");
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(plain).isCallFailure()),
                Context.FAILURE, Property.TYPE, CallFailedException.class, plain);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(null).isCallFailure()),
                Context.FAILURE, Property.TYPE, CallFailedException.class, null);
    }

    // --- the collected cascade ----------------------------------------------------------------------

    @Test
    void theCollectedErrorsAreReadOneAtATimeInOrder() {
        Other first = new Other(EntityId.ELEMENT.text());
        Other second = new Other(EntityId.OTHER_ELEMENT.text());
        CascadeException aggregate = new CascadeException(CALL, details(),
                List.of(elementAbort(first), elementAbort(second)));
        CascadeAbortAssert view = TransitionFailureAssert.assertThat(aggregate).isCascadeAbort();
        assertSame(view, view.hasErrorCount(2));
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasErrorCount(1)),
                Context.CASCADE_ABORT, Property.ERROR_COUNT, 1, 2);
        view.error(0).at(OTHERS, first, Flag.OFF, Switch.FLIP, Flag.ON);
        view.error(1).at(OTHERS, second, Flag.OFF, Switch.FLIP, Flag.ON);
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> view.error(0).at(OTHERS, second, Flag.OFF, Switch.FLIP, Flag.ON)),
                Context.CASCADE_ABORT.at(0), Property.ENTITY, second, first);
    }

    @Test
    void anIndexBeyondTheCollectedErrorsFailsAsAnAssertion() {
        CascadeAbortAssert view = TransitionFailureAssert.assertThat(
                new CascadeException(CALL, details(),
                        List.of(elementAbort(new Other(EntityId.ELEMENT.text()))))).isCascadeAbort();
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.error(1)),
                Context.CASCADE_ABORT, Property.indexPresent(1), true, false);
        assertThrows(IllegalArgumentException.class, () -> view.error(-1));
    }

    @Test
    void theAggregateHandsOverTheParentsJournalNotAnElements() {
        Entity entity = entity(State.NEW);
        ActionRecord ran = new ActionRecord(TestDomain.KEY, entity, State.NEW, Id.PREPARE, State.READY,
                PREPARE_ACTION, 0, ActionStatus.THREW);
        CascadeException aggregate = new CascadeException(CALL,
                new AbortDetails(TestDomain.KEY, entity, Optional.of(State.NEW), Optional.of(Id.PREPARE),
                        Optional.of(State.READY), Optional.of(PREPARE_ACTION), List.of(), List.of(ran)),
                List.of(elementAbort(new Other(EntityId.ELEMENT.text()))));
        TransitionFailureAssert.assertThat(aggregate).isCascadeAbort().journal()
                .hasSize(1).hasActionsExactly(PREPARE_ACTION).hasStatusesExactly(ActionStatus.THREW);
    }

    // --- the commit --------------------------------------------------------------------------------

    @Test
    void theCommitListsAndTheFailedEntityAreComparedByIdentityAndOrder() {
        Other written = new Other(EntityId.ELEMENT.text());
        Other twin = new Other(EntityId.ELEMENT.text());
        Other failed = new Other(EntityId.FAILED_WRITE.text());
        Other never = new Other(EntityId.OTHER_ELEMENT.text());
        assertEquals(written, twin);
        assertNotSame(written, twin);
        CommitFailureAssert view = TransitionFailureAssert.assertThat(new CommitFailedException(CALL, List.of(),
                List.of(written), failed, List.of(never), new IllegalStateException(Reason.SETTER_THREW.text())))
                .isCommitFailure();
        assertSame(view, view.hasAppliedExactly(written));
        assertSame(view, view.hasFailedEntity(failed));
        assertSame(view, view.hasPendingExactly(never));
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasAppliedExactly(twin)),
                Context.COMMIT_FAILURE.at(0), Property.APPLIED, twin, written);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasPendingExactly(twin)),
                Context.COMMIT_FAILURE.at(0), Property.PENDING, twin, never);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasFailedEntity(never)),
                Context.COMMIT_FAILURE, Property.FAILED_ENTITY, Optional.of(never), Optional.of(failed));
        assertFailure(assertThrows(GraphAssertionError.class, view::hasNoFailedEntity),
                Context.COMMIT_FAILURE, Property.FAILED_ENTITY, Optional.empty(), Optional.of(failed));
        CommitFailureAssert none = TransitionFailureAssert.assertThat(
                new CommitFailedException(CALL, List.of(), List.of(never), Reason.STATE_MOVED.text()))
                .isCommitFailure();
        assertSame(none, none.hasNoFailedEntity());
        assertFailure(assertThrows(GraphAssertionError.class, () -> none.hasFailedEntity(failed)),
                Context.COMMIT_FAILURE, Property.FAILED_ENTITY, Optional.of(failed), Optional.empty());
    }

    @Test
    void aCommitListOfTheWrongLengthOrOrderIsRejected() {
        Other first = new Other(EntityId.ELEMENT.text());
        Other second = new Other(EntityId.OTHER_ELEMENT.text());
        CommitFailureAssert view = TransitionFailureAssert.assertThat(
                new CommitFailedException(CALL, List.of(), List.of(first, second),
                        new Other(EntityId.FAILED_WRITE.text()), List.of(),
                        new IllegalStateException(Reason.SETTER_THREW.text()))).isCommitFailure();
        assertSame(view, view.hasPendingExactly());
        assertFailure(assertThrows(GraphAssertionError.class, view::hasAppliedExactly),
                Context.COMMIT_FAILURE, Property.APPLIED_SIZE, 0, 2);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasAppliedExactly(first)),
                Context.COMMIT_FAILURE, Property.APPLIED_SIZE, 1, 2);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasAppliedExactly(second, first)),
                Context.COMMIT_FAILURE.at(0), Property.APPLIED, second, first);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasPendingExactly(first)),
                Context.COMMIT_FAILURE, Property.PENDING_SIZE, 1, 0);
    }

    // --- the after-commit hook ---------------------------------------------------------------------

    @Test
    void theAfterCommitFailureNamesTheHookAndTheHopItWasRunningFor() {
        Other entity = new Other(EntityId.STRANGER.text());
        Other twin = new Other(EntityId.STRANGER.text());
        IllegalStateException cause = new IllegalStateException(Reason.AUDIT_DOWN.text());
        AfterCommitAssert view = TransitionFailureAssert.assertThat(
                afterCommit(OTHERS, entity, Flag.OFF, Switch.FLIP, Flag.ON, AUDIT_HOOK, cause)).isAfterCommit();
        assertSame(view, view.hasHookNamed(AUDIT_HOOK).at(OTHERS, entity, Flag.OFF, Switch.FLIP, Flag.ON));
        HookName persist = new HookName("persist");
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasHookNamed(persist)),
                Context.AFTER_COMMIT_FAILURE, Property.HOOK, persist, AUDIT_HOOK);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> view.at(TestDomain.KEY, entity(State.NEW), State.NEW, Id.PREPARE, State.READY)),
                Context.AFTER_COMMIT_FAILURE, Property.KEY, TestDomain.KEY, OTHERS);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> view.at(OTHERS, twin, Flag.OFF, Switch.FLIP, Flag.ON)),
                Context.AFTER_COMMIT_FAILURE, Property.ENTITY, twin, entity);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> view.at(OTHERS, entity, Flag.ON, Switch.FLIP, Flag.ON)),
                Context.AFTER_COMMIT_FAILURE, Property.FROM, Flag.ON, Flag.OFF);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> view.at(OTHERS, entity, Flag.OFF, Switch.TOGGLE, Flag.ON)),
                Context.AFTER_COMMIT_FAILURE, Property.TRANSITION, Switch.TOGGLE, Switch.FLIP);
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> view.at(OTHERS, entity, Flag.OFF, Switch.FLIP, Flag.OFF)),
                Context.AFTER_COMMIT_FAILURE, Property.TO, Flag.OFF, Flag.ON);
        view.records().hasSize(1);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.records().hasSize(2)),
                Context.AFTER_COMMIT_FAILURE.then(Part.RECORDS), Property.SIZE, 2, 1);
    }

    // --- null subjects: one case per expectation whose subject can be absent ------------------------

    @Test
    void nullSubjectFailsIsAbort() {
        assertFailure(assertThrows(GraphAssertionError.class, () -> TransitionFailureAssert.assertThat(null).isAbort()),
                Context.FAILURE, Property.TYPE, TransitionAbortedException.class, null);
    }

    @Test
    void nullSubjectFailsIsCascadeAbort() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(null).isCascadeAbort()),
                Context.FAILURE, Property.TYPE, CascadeException.class, null);
    }

    @Test
    void nullSubjectFailsIsCommitFailure() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(null).isCommitFailure()),
                Context.FAILURE, Property.TYPE, CommitFailedException.class, null);
    }

    @Test
    void nullSubjectFailsIsAfterCommit() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(null).isAfterCommit()),
                Context.FAILURE, Property.TYPE, AfterCommitException.class, null);
    }

    @Test
    void nullSubjectFailsIsInvalidGraph() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(null).isInvalidGraph()),
                Context.FAILURE, Property.TYPE, InvalidGraphException.class, null);
    }

    @Test
    void nullSubjectFailsHasCause() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(null).hasCause(RuntimeException.class)),
                Context.FAILURE, Property.CAUSE, RuntimeException.class, null);
    }

    @Test
    void nullSubjectFailsHasCauseSameAs() {
        IllegalStateException cause = new IllegalStateException(Reason.BOOM.text());
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(null).hasCauseSameAs(cause)),
                Context.FAILURE, Property.CAUSE, cause, null);
    }

    @Test
    void nullSubjectFailsHasNoCause() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> TransitionFailureAssert.assertThat(null).hasNoCause()),
                Context.FAILURE, Property.CAUSE, Reported.NO_CAUSE, null);
    }

    @Test
    void nullSubjectFailsHasCodesExactly() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> InvalidGraphAssert.assertThat(null).hasCodesExactly(DiagnosticCode.SG102)),
                Context.INVALID_GRAPH, Property.CODES, List.of(DiagnosticCode.SG102), null);
    }

    @Test
    void nullSubjectFailsHasProblemCount() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> InvalidGraphAssert.assertThat(null).hasProblemCount(1)),
                Context.INVALID_GRAPH, Property.PROBLEM_COUNT, 1, null);
    }

    // --- null arguments stay programming errors ----------------------------------------------------

    @Test
    void aNullRequiredArgumentIsAnArgumentErrorEvenWhenTheSubjectIsNull() {
        assertThrows(NullPointerException.class, () -> TransitionFailureAssert.assertThat(null).hasCause(null));
        assertThrows(NullPointerException.class, () -> TransitionFailureAssert.assertThat(null).hasCauseSameAs(null));
        assertThrows(NullPointerException.class,
                () -> InvalidGraphAssert.assertThat(null).hasCodesExactly((DiagnosticCode[]) null));
    }

    @Test
    void aNullRequiredArgumentOfANarrowedViewIsAnArgumentError() {
        Entity entity = entity(State.NEW);
        AbortAssert abort = TransitionFailureAssert.assertThat(
                new TransitionAbortedException(CALL, CallPhase.ACTION, details(), Reason.REFUSED.text())).isAbort();
        assertThrows(NullPointerException.class,
                () -> abort.at(null, entity, State.NEW, Id.PREPARE, State.READY));
        assertThrows(NullPointerException.class,
                () -> abort.at(TestDomain.KEY, null, State.NEW, Id.PREPARE, State.READY));
        assertThrows(NullPointerException.class,
                () -> abort.at(TestDomain.KEY, entity, null, Id.PREPARE, State.READY));
        assertThrows(NullPointerException.class,
                () -> abort.at(TestDomain.KEY, entity, State.NEW, null, State.READY));
        assertThrows(NullPointerException.class,
                () -> abort.at(TestDomain.KEY, entity, State.NEW, Id.PREPARE, null));
        assertThrows(NullPointerException.class, () -> abort.hasActionNamed(null));
        assertThrows(NullPointerException.class, () -> abort.hasCascadePathExactly(null));
        AfterCommitAssert after = TransitionFailureAssert.assertThat(
                afterCommit(TestDomain.KEY, entity, State.NEW, Id.PREPARE, State.READY, AUDIT_HOOK,
                        new IllegalStateException(Reason.BOOM.text()))).isAfterCommit();
        assertThrows(NullPointerException.class, () -> after.hasHookNamed(null));
        assertThrows(NullPointerException.class, () -> after.at(null, entity, State.NEW, Id.PREPARE, State.READY));
        CommitFailureAssert commit = TransitionFailureAssert.assertThat(
                new CommitFailedException(CALL, List.of(), List.of(), "nothing")).isCommitFailure();
        assertThrows(NullPointerException.class, () -> commit.hasFailedEntity(null));
        assertThrows(NullPointerException.class, () -> commit.hasAppliedExactly((Object[]) null));
        assertThrows(NullPointerException.class, () -> commit.hasPendingExactly((Object[]) null));
    }

    // --- fixtures ----------------------------------------------------------------------------------

    private static final MachineKey<Other, Flag, Switch> OTHERS =
            MachineKey.of(Other.class, Flag.class, Switch.class);

    /** States of {@link Other}, a machine that exists only to be named where the subject's is expected. */
    enum Flag { OFF, ON }

    /** Transition identifiers of that machine; {@code TOGGLE} is never declared by an edge. */
    enum Switch { FLIP, TOGGLE }

    /** Entity of that machine: a record, so two instances can be equal and still not be the same one. */
    record Other(String id) { }

    /** A cause that compares equal to a twin, so an identity expectation cannot be met by equality. */
    static final class EqualCause extends RuntimeException {

        EqualCause(String message) {
            super(message);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof EqualCause that && String.valueOf(getMessage()).equals(that.getMessage());
        }

        @Override
        public int hashCode() {
            return String.valueOf(getMessage()).hashCode();
        }
    }

    private static final MachineCall CALL =
            new MachineCall(TestDomain.KEY, entity(State.NEW),
                    CallRequest.EXECUTE, Optional.of(Id.PREPARE), CallOrigin.APPLICATION);

    /** The failure of a hook on the committed hop {@code from -transition-> to}, the only hop of its call. */
    private static <E, S extends Enum<S>, T extends Enum<T>> AfterCommitException afterCommit(
            MachineKey<E, S, T> key, E entity, S from, T transition, S to, HookName hook, Throwable cause) {
        TransitionRecord<E, S, T> hop = new TransitionRecord<>(key, entity, from, transition, to, TransitionKind.MOVE,
                Optional.empty(), 0);
        return new AfterCommitException(CALL, List.of(), List.of(hop), hop, hook, cause);
    }

    private static AbortDetails details() {
        return new AbortDetails(TestDomain.KEY, entity(State.NEW), Optional.of(State.NEW),
                Optional.of(Id.PREPARE), Optional.of(State.READY), Optional.of(PREPARE_ACTION),
                List.of(), List.of());
    }

    private static TransitionAbortedException elementAbort(Other entity) {
        return new TransitionAbortedException(CALL, CallPhase.ACTION, new AbortDetails(OTHERS, entity,
                Optional.of(Flag.OFF), Optional.of(Switch.FLIP), Optional.of(Flag.ON), Optional.empty(), List.of(),
                List.of()), "rejected inside a cascade");
    }
}
