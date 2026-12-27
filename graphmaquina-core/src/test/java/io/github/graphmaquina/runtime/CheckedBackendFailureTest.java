package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docs;
import static io.github.graphmaquina.fixtures.DocParts.SUBMIT_ACTION;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.DISCARD;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.FlowSamples.HIDDEN_NOTE;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.SharedTexts.UNPRINTABLE;
import static io.github.graphmaquina.fixtures.SharedTexts.UNREACHED;
import static io.github.graphmaquina.fixtures.SharedTexts.toStringThrew;
import static io.github.graphmaquina.runtime.AskedCall.SUBMIT_OF_A_DOC;
import static io.github.graphmaquina.runtime.GivenReasons.ACTION_FAILED;
import static io.github.graphmaquina.runtime.GivenReasons.CLOCK_STOPPED;
import static io.github.graphmaquina.runtime.GivenReasons.DISK_FULL;
import static io.github.graphmaquina.runtime.GivenReasons.METRICS_DOWN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.FlowEntry;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineCall;
import io.github.graphmaquina.api.MachineObserver;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.OutcomeCode;
import io.github.graphmaquina.api.OutcomeStatus;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.LibraryLog;
import io.github.graphmaquina.fixtures.LogLines;
import io.github.graphmaquina.fixtures.LogMark;
import java.io.IOException;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.function.UnaryOperator;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * A log backend, the backend of the observers' warning or a trail clock that throws a checked exception it never
 * declared, as Kotlin code or a sneaky throw can, is held to the rule of one that throws a RuntimeException: the log
 * loses its line or counts its level as off and the warning is lost, neither of which changes how the call ends, and a
 * clock failure fails the call, as the cause of its abort, or, on the instant of the Failed entry, is suppressed.
 */
class CheckedBackendFailureTest {

    @SuppressWarnings("unchecked")
    private static <X extends Throwable> void sneaky(Throwable thrown) throws X {
        throw (X) thrown;
    }

    private static void throwUndeclared(Throwable checked) {
        CheckedBackendFailureTest.<RuntimeException>sneaky(checked);
    }

    /** A java.util.logging handler that throws an undeclared IOException on the lines that have its mark. */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    static final class FailingHandler extends Handler {
        private final LogMark target;

        @Override
        public void publish(LogRecord record) {
            if (target.isIn(record)) {
                throwUndeclared(new IOException(DISK_FULL));
            }
        }

        @Override
        public void flush() { }

        @Override
        public void close() { }
    }

    /** A System.Logger whose level check or whose write throws an undeclared IOException. */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    static final class FailingLogger implements System.Logger {
        private final boolean checking;

        @Override
        public String getName() {
            return "failing";
        }

        @Override
        public boolean isLoggable(Level level) {
            if (checking) {
                throwUndeclared(new IOException(DISK_FULL));
            }
            return true;
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String message, Throwable thrown) {
            throwUndeclared(new IOException(DISK_FULL));
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            throwUndeclared(new IOException(DISK_FULL));
        }
    }

    @Test
    void aFlowLineWhoseBackendThrowsACheckedExceptionNeitherAbortsNorRoutesTheStep() {
        Doc doc = new Doc(1, DRAFT);
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.action(SUBMIT_ACTION,
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(HIDDEN_NOTE, "written");
                            return ActionOutcome.ok();
                        }).failsOn(IOException.class).onFailure(DISCARD));
        FailingHandler handler = new FailingHandler(LogMark.FLOW_PUT);
        Logger logger = Logger.getLogger(CallLog.class.getPackageName());
        try (LibraryLog log = LibraryLog.runtime(Level.FINER)) {
            logger.addHandler(handler);
            try {
                Outcome<Doc, DocStatus, DocTransition> outcome = StateMachines.from(graph)
                        .state(Doc::status, Doc::setStatus).build().execute(doc, SUBMIT);
                assertEquals(OutcomeCode.APPLIED, outcome.code());
                assertEquals(Optional.of("written"), outcome.flow().get(HIDDEN_NOTE));
                assertEquals(true, log.records().stream().anyMatch(LogMark.FLOW_PUT::isIn));
            } finally {
                logger.removeHandler(handler);
            }
        }
        assertEquals(REVIEW, doc.status());
    }

    @Test
    void aCommittedLineWhoseBackendThrowsACheckedExceptionLeavesTheCallApplied() {
        Doc doc = new Doc(1, DRAFT);
        ObserverTest.Recorder recorder = new ObserverTest.Recorder();
        FailingHandler handler = new FailingHandler(LogMark.COMMITTED);
        Logger logger = Logger.getLogger(CallLog.class.getPackageName());
        try (LibraryLog log = LibraryLog.runtime(Level.FINE)) {
            logger.addHandler(handler);
            try (MachineRegistry registry = MachineRegistry.builder().observer(recorder)
                    .add(StateMachines.from(docs(UnaryOperator.identity())).state(Doc::status, Doc::setStatus)
                            .identity(Doc::id)).build()) {
                assertEquals(OutcomeCode.APPLIED, registry.of(DOCS).execute(doc, SUBMIT).code());
                assertEquals(true, log.records().stream().anyMatch(LogMark.COMMITTED::isIn));
            } finally {
                logger.removeHandler(handler);
            }
        }
        assertEquals(List.of(SUBMIT_OF_A_DOC.started(),
                SUBMIT_OF_A_DOC.completed(OutcomeStatus.APPLIED)), recorder.events);
        assertEquals(REVIEW, doc.status());
    }

    @Test
    void aLevelCheckThatThrowsACheckedExceptionCountsAsOff() {
        assertSame(CallLog.OFF, CallLog.open(new FailingLogger(true), Optional.empty()));
    }

    @Test
    void aWriteThatThrowsACheckedExceptionLosesItsLine() {
        CallLog log = CallLog.open(new FailingLogger(false), Optional.empty());
        log.debug(LogLines.START);
        log.trace(0, "resolved Doc/DocStatus#1 DRAFT -SUBMIT-> REVIEW kind=MOVE");
        assertEquals(true, log.debug());
    }

    @Test
    void aValueWhoseToStringThrowsACheckedExceptionPrintsAMarker() {
        Object unprintable = new Object() {
            @Override
            public String toString() {
                throwUndeclared(new IOException(UNPRINTABLE));
                return UNREACHED;
            }
        };
        assertEquals(toStringThrew(IOException.class), CallLog.show(unprintable));
    }

    @Test
    void aWarningBackendThatThrowsACheckedExceptionLetsTheCallRunForEveryObserver() {
        Doc doc = new Doc(1, DRAFT);
        ObserverTest.Recorder recorder = new ObserverTest.Recorder();
        MachineObserver failing = new MachineObserver() {
            @Override
            public void onStarted(MachineCall call) {
                throw new IllegalStateException(METRICS_DOWN);
            }
        };
        FailingHandler handler = new FailingHandler(LogMark.OBSERVER_THREW);
        Logger logger = LibraryLog.logger();
        try (LibraryLog log = LibraryLog.capture()) {
            logger.addHandler(handler);
            try (MachineRegistry registry = MachineRegistry.builder().observer(failing).observer(recorder)
                    .add(StateMachines.from(docs(UnaryOperator.identity())).state(Doc::status, Doc::setStatus)
                            .identity(Doc::id)).build()) {
                assertEquals(OutcomeCode.APPLIED, registry.of(DOCS).execute(doc, SUBMIT).code());
                assertEquals(List.of(true), log.records().stream().map(LogMark.OBSERVER_THREW::isIn).toList());
            } finally {
                logger.removeHandler(handler);
            }
        }
        assertEquals(List.of(SUBMIT_OF_A_DOC.started(),
                SUBMIT_OF_A_DOC.completed(OutcomeStatus.APPLIED)), recorder.events);
        assertEquals(REVIEW, doc.status());
    }

    @Test
    void aTrailClockThatThrowsACheckedExceptionOnAHopFailsTheCall() {
        Doc doc = new Doc(1, DRAFT);
        ObserverTest.Recorder recorder = new ObserverTest.Recorder();
        IOException offline = new IOException(CLOCK_STOPPED);
        InstantSource clock = () -> {
            throwUndeclared(offline);
            return Instant.EPOCH;
        };
        try (MachineRegistry registry = MachineRegistry.builder().observer(recorder)
                .add(StateMachines.from(docs(UnaryOperator.identity())).state(Doc::status, Doc::setStatus)
                        .identity(Doc::id).clock(clock).recordTrail()).build()) {
            TransitionAbortedException thrown = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(DOCS).execute(doc, SUBMIT));
            assertSame(offline, thrown.getCause());
        }
        assertEquals(List.of(SUBMIT_OF_A_DOC.started(),
                SUBMIT_OF_A_DOC.failed(CallPhase.ACTION, StatesWritten.NONE, TransitionAbortedException.class)),
                recorder.events);
        assertEquals(DRAFT, doc.status());
    }

    @Test
    void aTrailClockThatThrowsACheckedExceptionOnTheFailedEntryIsSuppressed() {
        Doc doc = new Doc(1, DRAFT);
        ObserverTest.Recorder recorder = new ObserverTest.Recorder();
        IOException offline = new IOException(CLOCK_STOPPED);
        int[] reads = {0};
        InstantSource clock = () -> {
            if (++reads[0] == 2) {
                throwUndeclared(offline);
            }
            return Instant.EPOCH;
        };
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.action(SUBMIT_ACTION,
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw new IllegalArgumentException(ACTION_FAILED);
                        }));
        try (MachineRegistry registry = MachineRegistry.builder().observer(recorder)
                .add(StateMachines.from(graph).state(Doc::status, Doc::setStatus).identity(Doc::id)
                        .clock(clock).recordTrail()).build()) {
            TransitionAbortedException thrown = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(DOCS).execute(doc, SUBMIT));
            assertEquals(List.of(offline), List.of(thrown.getSuppressed()));
            List<FlowEntry> trail = thrown.flow().trail();
            assertEquals(1, trail.size());
            assertInstanceOf(FlowEntry.Hop.class, trail.get(0));
        }
        assertEquals(List.of(SUBMIT_OF_A_DOC.started(),
                SUBMIT_OF_A_DOC.failed(CallPhase.ACTION, StatesWritten.NONE, TransitionAbortedException.class)),
                recorder.events);
        assertEquals(DRAFT, doc.status());
    }
}
