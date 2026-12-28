package io.github.graphmaquina.error;

import static io.github.graphmaquina.fixtures.CallbackNames.ACTION;
import static io.github.graphmaquina.fixtures.SharedReasons.NO;
import static io.github.graphmaquina.fixtures.SharedTexts.BOOM;
import static io.github.graphmaquina.fixtures.SharedTexts.DECLINED;
import static io.github.graphmaquina.fixtures.SharedTexts.ENTITY;
import static io.github.graphmaquina.fixtures.SharedTexts.JANUARY_EDGE;
import static io.github.graphmaquina.fixtures.SharedTexts.NULL_ENTITY;
import static io.github.graphmaquina.fixtures.SharedTexts.NULL_TRANSITION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import io.github.graphmaquina.api.SubmachineStart;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.api.TransitionRecord;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.fixtures.CallbackNames;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.HookName;
import java.time.DayOfWeek;
import java.time.Month;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** What the exception types carry and what their messages name, built by hand without running a machine. */
class ExceptionsTest {

    private static final MachineKey<String, DayOfWeek, Month> KEY =
            MachineKey.of(String.class, DayOfWeek.class, Month.class);
    private static final String FIRST = "a";
    private static final String SECOND = "b";
    private static final String THIRD = "c";
    private static final String MESSAGE = "m";
    private static final MachineCall CALL = new MachineCall(KEY, ENTITY,
            CallRequest.EXECUTE, Optional.of(Month.JANUARY), CallOrigin.APPLICATION);
    private static final ActionRecord RAN =
            new ActionRecord(KEY, ENTITY, DayOfWeek.MONDAY, Month.JANUARY, DayOfWeek.TUESDAY, ACTION, 0,
            ActionStatus.OK);

    private static CascadeStep step(String identity) {
        return new CascadeStep(KEY, Optional.of(identity));
    }

    private static AbortDetails details() {
        return new AbortDetails(KEY, ENTITY, Optional.of(DayOfWeek.MONDAY), Optional.of(Month.JANUARY),
                Optional.of(DayOfWeek.TUESDAY), Optional.of(ACTION),
                List.of(step(ENTITY)), List.of(RAN));
    }

    @Test
    void invalidGraphListsProblemsInMessageAndCodes() {
        InvalidGraphException error = new InvalidGraphException(KEY, List.of(
                new InvalidGraphException.Problem(DiagnosticCode.SG102, "duplicate transition"),
                new InvalidGraphException.Problem(DiagnosticCode.SG201, "no initial")));
        assertEquals(List.of(DiagnosticCode.SG102, DiagnosticCode.SG201), error.codes());
        assertTrue(error.getMessage().contains("[" + DiagnosticCode.SG102 + "] duplicate transition"));
        assertTrue(error.getMessage().startsWith("the graph String/DayOfWeek has 2 problem(s):"));
    }

    @Test
    void aProblemRefusesNoCodeAndABlankMessage() {
        assertThrows(NullPointerException.class, () -> new InvalidGraphException.Problem(null, MESSAGE));
        assertEquals("message must not be blank", assertThrows(IllegalArgumentException.class,
                () -> new InvalidGraphException.Problem(DiagnosticCode.SG102, " ")).getMessage());
    }

    @Test
    void abortedCarriesItsCallItsPhaseDetailsAndCause() {
        IllegalStateException cause = new IllegalStateException(BOOM);
        TransitionAbortedException error =
                new TransitionAbortedException(CALL, CallPhase.ACTION, details(), "the action threw", cause);
        assertSame(CALL, error.call());
        assertEquals(CallPhase.ACTION, error.phase());
        assertEquals(StatesWritten.NONE, error.statesWritten());
        assertEquals(List.of(RAN), error.journal());
        assertSame(cause, error.getCause());
        assertEquals(Optional.of(DayOfWeek.MONDAY), error.from());
        assertEquals(Optional.of(Month.JANUARY), error.transition());
        assertEquals(Optional.of(DayOfWeek.TUESDAY), error.to());
        assertEquals(Optional.of(ACTION), error.action());
        assertTrue(error.getMessage().contains(JANUARY_EDGE));
        assertTrue(error.getMessage().contains("[route String/DayOfWeek#e]"));
    }

    @Test
    void anAbortHappensBeforeTheCommit() {
        for (CallPhase phase : List.of(CallPhase.COMMIT, CallPhase.HOOK, CallPhase.REACTIONS)) {
            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                    () -> new TransitionAbortedException(CALL, phase, details(), NO.text()));
            assertEquals("an abort happens before the commit, not in " + phase, refused.getMessage());
        }
        assertThrows(NullPointerException.class,
                () -> new TransitionAbortedException(null, CallPhase.ACTION, details(), NO.text()));
        assertThrows(NullPointerException.class,
                () -> new TransitionAbortedException(CALL, null, details(), NO.text()));
    }

    /** Before an edge is resolved there is no destination to report, and none is invented. */
    @Test
    void detailsBeforeResolutionCarryNeitherIdentityNorDestination() {
        AbortDetails unresolved = new AbortDetails(KEY, ENTITY, Optional.of(DayOfWeek.MONDAY), Optional.empty(),
                Optional.empty(), Optional.empty(), List.of(), List.of());
        assertEquals("MONDAY", unresolved.describeEdge());
        TransitionAbortedException error =
                new TransitionAbortedException(CALL, CallPhase.RESOLVE, unresolved, "no watch left");
        assertEquals(Optional.empty(), error.to());
        assertTrue(error.getMessage().contains("String/DayOfWeek MONDAY: no watch left"));

        AbortDetails requested = new AbortDetails(KEY, ENTITY, Optional.of(DayOfWeek.MONDAY),
                Optional.of(Month.JANUARY), Optional.empty(), Optional.empty(), List.of(), List.of());
        assertEquals("MONDAY -JANUARY-> ?", requested.describeEdge());
    }

    /** Before the state was read there is no state to report either. */
    @Test
    void detailsBeforeTheStateReadReportAQuestionMarkForIt() {
        AbortDetails unread = new AbortDetails(KEY, ENTITY, Optional.empty(), Optional.of(Month.JANUARY),
                Optional.empty(), Optional.empty(), List.of(), List.of());
        assertEquals("? -JANUARY-> ?", unread.describeEdge());
        AbortDetails reevaluation = new AbortDetails(KEY, ENTITY, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), List.of(), List.of());
        assertEquals("?", reevaluation.describeEdge());
    }

    @Test
    void subtypesKeepPayloadAndTheirPhase() {
        UnhandledFailureException unhandled = new UnhandledFailureException(CALL, details(), DECLINED);
        assertEquals("declined", unhandled.reason());
        assertEquals(CallPhase.ACTION, unhandled.phase());
        CascadeCycleException cycle = new CascadeCycleException(CALL, details(),
                List.of(step(FIRST), step(SECOND), step(FIRST)), Month.MAY, Month.JULY);
        assertEquals("transition aborted in String/DayOfWeek " + JANUARY_EDGE + ": cascade cycle "
                + "String/DayOfWeek#a → String/DayOfWeek#b → String/DayOfWeek#a; in flight running MAY and requested "
                + "JULY [route String/DayOfWeek#e]", cycle.getMessage());
        assertEquals(List.of(step(FIRST), step(SECOND), step(FIRST)), cycle.route());
        assertEquals(Month.MAY, cycle.inFlightTransition());
        assertEquals(Month.JULY, cycle.requestedTransition());
        assertEquals(CallPhase.ACTION, cycle.phase());
        PoisonedUnitOfWorkException poisoned = new PoisonedUnitOfWorkException(CALL, details(), unhandled);
        assertSame(unhandled, poisoned.original());
        assertSame(unhandled, poisoned.getCause());
        CascadeException collected = new CascadeException(CALL, details(), List.of(unhandled));
        assertEquals(1, collected.errors().size());
        assertEquals(CallPhase.ACTION, new CascadeDepthExceededException(CALL, details(), 3).phase());
        assertEquals(CallPhase.RESOLVE, new WatchChainExceededException(CALL, details(), 3).phase());
    }

    @Test
    void unknownPeerListsRegistered() {
        UnknownPeerMachineException error = new UnknownPeerMachineException(KEY, List.of());
        assertTrue(error.getMessage().contains("String/DayOfWeek"));
        assertEquals(KEY, error.requested());
    }

    @Test
    void unknownFacadeListsRegistered() {
        UnknownFacadeException error = new UnknownFacadeException(String.class, List.of(Integer.class));
        assertTrue(error.getMessage().contains("java.lang.String"));
        assertTrue(error.getMessage().contains("java.lang.Integer"));
        assertEquals(String.class, error.requested());
    }

    @Test
    void commitFailedSeparatesAppliedFailedAndPending() {
        IllegalStateException setter = new IllegalStateException("setter");
        CommitFailedException partial =
                new CommitFailedException(CALL, List.of(RAN), List.of(FIRST), SECOND, List.of(THIRD), setter);
        assertEquals(List.of(FIRST), partial.applied());
        assertEquals(Optional.of(SECOND), partial.failedEntity());
        assertEquals(List.of(THIRD), partial.pending());
        assertEquals(CallPhase.COMMIT, partial.phase());
        assertEquals(StatesWritten.PARTIAL, partial.statesWritten());
        assertEquals(List.of(RAN), partial.journal());
        assertEquals("phase 2 failed: a setter threw " + setter + "; applied 1, failed 1, pending 1",
                partial.getMessage());
        CommitFailedException none =
                new CommitFailedException(CALL, List.of(), List.of(FIRST, SECOND), "the state moved");
        assertEquals(StatesWritten.NONE, none.statesWritten());
        assertEquals(Optional.empty(), none.failedEntity());
        assertEquals("phase 2 failed: the state moved; applied 0, pending 2", none.getMessage());
        assertThrows(NullPointerException.class, () -> new StateMachineException(null));
    }

    @Test
    void afterCommitCarriesTheHookTheHopAndTheRecords() {
        IllegalStateException cause = new IllegalStateException("ledger down");
        TransitionRecord<String, DayOfWeek, Month> hop = new TransitionRecord<>(KEY, ENTITY, DayOfWeek.MONDAY,
                Month.JANUARY, DayOfWeek.TUESDAY, TransitionKind.ACTION, Optional.of(ACTION), 0);
        AfterCommitException error = new AfterCommitException(CALL, List.of(RAN), List.of(hop), hop,
                new HookName("bookHold"), cause);
        assertSame(cause, error.getCause());
        assertEquals(new HookName("bookHold"), error.hook());
        assertSame(hop, error.hop());
        assertEquals(List.of(hop), error.records());
        assertEquals(CallPhase.HOOK, error.phase());
        assertEquals(StatesWritten.ALL, error.statesWritten());
        assertEquals(List.of(RAN), error.journal());
        assertEquals("the states of String/DayOfWeek JANUARY are already written, but the hook 'bookHold' failed",
                error.getMessage());
        assertEquals(List.of(), error.starts());
    }

    @Test
    void afterCommitCarriesTheStartsOfTheCall() {
        TransitionRecord<String, DayOfWeek, Month> hop = new TransitionRecord<>(KEY, ENTITY, DayOfWeek.MONDAY,
                Month.JANUARY, DayOfWeek.TUESDAY, TransitionKind.MOVE, Optional.empty(), 0);
        MachineKey<Integer, Month, DayOfWeek> child = MachineKey.of(Integer.class, Month.class, DayOfWeek.class);
        SubmachineStart<Integer, Month, DayOfWeek> start = new SubmachineStart<>(child, 7, Month.MAY, Month.JANUARY,
                KEY, ENTITY, DayOfWeek.TUESDAY, 0);
        List<SubmachineStart<?, ?, ?>> starts = new ArrayList<>(List.of(start));
        AfterCommitException error = new AfterCommitException(CALL, List.of(), List.of(hop), starts, hop,
                new HookName("audit"),
                new IllegalStateException("down"));
        starts.clear();
        assertEquals(List.of(start), error.starts());
        assertThrows(UnsupportedOperationException.class, () -> error.starts().clear());
        assertEquals(List.of(hop), error.records());
    }

    /** It names the child machine and both bindings, never an entity. */
    @Test
    void ambiguousParentNamesTheChildAndBothBindings() {
        MachineKey<Integer, Month, DayOfWeek> parent = MachineKey.of(Integer.class, Month.class, DayOfWeek.class);
        AmbiguousParentException error = new AmbiguousParentException(KEY, parent, Month.MARCH, parent, Month.MAY);
        assertEquals(KEY, error.child());
        assertEquals(List.of(parent, parent), error.parents());
        assertEquals(List.of(Month.MARCH, Month.MAY), error.nodes());
        assertEquals("String/DayOfWeek is bound to two active parents: Integer/Month in MARCH and Integer/Month in MAY",
                error.getMessage());
        assertThrows(UnsupportedOperationException.class, () -> error.parents().clear());
        assertThrows(NullPointerException.class,
                () -> new AmbiguousParentException(KEY, parent, Month.MARCH, parent, null));
    }

    /** A check is not a call: it reports what it asked, the message it was given and the cause, and nothing more. */
    @Test
    void anEligibilityCheckCarriesWhatItAskedAndKeepsItsMessage() {
        IllegalStateException cause = new IllegalStateException("guard down");
        EligibilityCheckException error = new EligibilityCheckException(KEY, ENTITY, Month.JANUARY,
                Optional.of(DayOfWeek.MONDAY), Optional.of(CallbackNames.REVIEWED), "the check failed",
                Optional.of(cause));
        assertEquals(KEY, error.key());
        assertEquals(ENTITY, error.entity());
        assertEquals(Month.JANUARY, error.transition());
        assertEquals(Optional.of(DayOfWeek.MONDAY), error.from());
        assertEquals(Optional.of(new GuardName("reviewed")), error.guard());
        assertEquals("the check failed", error.getMessage());
        assertSame(cause, error.getCause());
        assertFalse(CallFailedException.class.isInstance(error));
    }

    @Test
    void anEligibilityCheckThatReadNoStateNorRanAGuardHasNeitherAndMayHaveNoCause() {
        EligibilityCheckException error = new EligibilityCheckException(KEY, ENTITY, Month.JANUARY, Optional.empty(),
                Optional.empty(), "the state is null", Optional.empty());
        assertEquals(Optional.empty(), error.from());
        assertEquals(Optional.empty(), error.guard());
        assertNull(error.getCause());
        assertEquals("the state is null", error.getMessage());
    }

    @Test
    void anEligibilityCheckRefusesANullArgument() {
        assertEquals("key is marked non-null but is null", assertThrows(NullPointerException.class,
                () -> check(null, ENTITY, Month.JANUARY, Optional.empty(), Optional.empty(), MESSAGE, Optional.empty()))
                .getMessage());
        assertEquals(NULL_ENTITY, assertThrows(NullPointerException.class,
                () -> check(KEY, null, Month.JANUARY, Optional.empty(), Optional.empty(), MESSAGE, Optional.empty()))
                .getMessage());
        assertEquals(NULL_TRANSITION, assertThrows(NullPointerException.class,
                () -> check(KEY, ENTITY, null, Optional.empty(), Optional.empty(), MESSAGE, Optional.empty()))
                .getMessage());
        assertEquals("from is marked non-null but is null", assertThrows(NullPointerException.class,
                () -> check(KEY, ENTITY, Month.JANUARY, null, Optional.empty(), MESSAGE, Optional.empty()))
                .getMessage());
        assertEquals("guard is marked non-null but is null", assertThrows(NullPointerException.class,
                () -> check(KEY, ENTITY, Month.JANUARY, Optional.empty(), null, MESSAGE, Optional.empty()))
                .getMessage());
        assertEquals("message", assertThrows(NullPointerException.class,
                () -> check(KEY, ENTITY, Month.JANUARY, Optional.empty(), Optional.empty(), null, Optional.empty()))
                .getMessage());
        assertEquals("cause is marked non-null but is null", assertThrows(NullPointerException.class,
                () -> check(KEY, ENTITY, Month.JANUARY, Optional.empty(), Optional.empty(), MESSAGE, null))
                .getMessage());
    }

    private static EligibilityCheckException check(MachineKey<?, ?, ?> key, Object entity, Month transition,
                                                   Optional<Enum<?>> from, Optional<GuardName> guard, String message,
                                                   Optional<Throwable> cause) {
        return new EligibilityCheckException(key, entity, transition, from, guard, message, cause);
    }
}
