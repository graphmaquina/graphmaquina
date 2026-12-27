package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docs;
import static io.github.graphmaquina.fixtures.DocGraphs.plain;
import static io.github.graphmaquina.fixtures.DocMachines.registry;
import static io.github.graphmaquina.fixtures.DocParts.READY_GUARD;
import static io.github.graphmaquina.fixtures.DocParts.REVIEW_ACTION;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.LogLines.lines;
import static io.github.graphmaquina.fixtures.SharedTexts.REVIEWER_UNAVAILABLE;
import static io.github.graphmaquina.runtime.GivenReasons.DISK_FULL;
import static io.github.graphmaquina.runtime.GivenReasons.HANDLER_INVARIANT;
import static io.github.graphmaquina.runtime.GivenReasons.NOT_READY;
import static io.github.graphmaquina.runtime.GivenReasons.UNREADABLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.CallFailure;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.MachineCall;
import io.github.graphmaquina.api.MachineObserver;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.OutcomeCode;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.Fatal;
import io.github.graphmaquina.fixtures.LibraryLog;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * The DEBUG lines of the runtime log when the backend that writes them throws, read through
 * {@code java.util.logging} at {@code FINE} like those of {@link RuntimeLogDebugTest}. A backend that throws a
 * RuntimeException changes nothing about the call; one that throws an Error ends the call with that very Error,
 * whatever line it throws on, and the observers hear that Error as the end of the call, in the phase the call reached
 * and with what it wrote.
 */
class RuntimeLogBackendFailureTest {

    /** The Error that the backend throws. */
    private final Fatal broken = new Fatal(HANDLER_INVARIANT);

    /** What an observer heard of a call, with the failure when the call failed. */
    private record Event(Heard heard, Optional<CallFailure> failure) { }

    /** The end of a call in the very Error of the backend. */
    private Event failed(CallPhase phase, StatesWritten written) {
        return new Event(Heard.FAILED, Optional.of(new CallFailure(phase, written, broken)));
    }

    @Test
    void aBackendThatThrowsARuntimeExceptionChangesNothing() {
        Doc doc = new Doc("1", DRAFT);
        Handler failing = new Handler() {
            @Override
            public void publish(LogRecord record) {
                throw new IllegalStateException(DISK_FULL);
            }

            @Override
            public void flush() { }

            @Override
            public void close() { }
        };
        Logger runtime = Logger.getLogger(CallLog.class.getPackageName());
        try (MachineRegistry registry = registry(plain()); LibraryLog log = LibraryLog.runtime(Level.FINE)) {
            runtime.addHandler(failing);
            try {
                assertEquals(OutcomeCode.APPLIED, registry.of(DOCS).execute(doc, SUBMIT).code());
            } finally {
                runtime.removeHandler(failing);
            }
            assertEquals(3, log.records().size());
            assertEquals(REVIEW, doc.status());
        }
    }

    @Test
    void aBackendErrorPropagates() {
        Doc doc = new Doc("1", DRAFT);
        Handler failing = new Handler() {
            @Override
            public void publish(LogRecord record) {
                throw broken;
            }

            @Override
            public void flush() { }

            @Override
            public void close() { }
        };
        Logger runtime = Logger.getLogger(CallLog.class.getPackageName());
        try (MachineRegistry registry = registry(plain()); LibraryLog log = LibraryLog.runtime(Level.FINE)) {
            runtime.addHandler(failing);
            try {
                assertSame(broken, assertThrows(Fatal.class, () -> registry.of(DOCS).execute(doc, SUBMIT)));
            } finally {
                runtime.removeHandler(failing);
            }
            assertEquals(List.of("FINE call=A start Doc/DocStatus SUBMIT"), lines(log));
            assertEquals(DRAFT, doc.status());
        }
    }

    /**
     * The start line is written inside the try that tells the observers of an Error: a backend that throws an Error
     * on that line ends the call, of execute as of reevaluate or choose, and the observers, told the call started, are
     * told it failed with that very Error.
     */
    @Test
    void anErrorOfTheBackendOnTheStartLineReachesTheObservers() {
        Handler failing = new Handler() {
            @Override
            public void publish(LogRecord record) {
                throw broken;
            }

            @Override
            public void flush() { }

            @Override
            public void close() { }
        };
        List<Event> heard = new ArrayList<>();
        MachineObserver observer = new MachineObserver() {
            @Override
            public void onStarted(MachineCall call) {
                heard.add(new Event(Heard.STARTED, Optional.empty()));
            }

            @Override
            public void onFailed(MachineCall call, CallFailure failure, Duration elapsed) {
                heard.add(new Event(Heard.FAILED, Optional.of(failure)));
            }
        };
        Logger runtime = Logger.getLogger(CallLog.class.getPackageName());
        try (MachineRegistry registry = MachineRegistry.builder()
                .add(StateMachines.from(plain()).state(Doc::status, Doc::setStatus).identity(Doc::id))
                .observer(observer)
                .build(); LibraryLog log = LibraryLog.runtime(Level.FINE)) {
            runtime.addHandler(failing);
            try {
                assertSame(broken, assertThrows(Fatal.class,
                        () -> registry.of(DOCS).execute(new Doc("1", DRAFT), SUBMIT)));
                assertSame(broken, assertThrows(Fatal.class, () -> registry.of(DOCS).reevaluate(new Doc("2", DRAFT))));
                assertSame(broken, assertThrows(Fatal.class,
                        () -> registry.of(DOCS).choose(new Doc("3", DRAFT), List.of(SUBMIT))));
            } finally {
                runtime.removeHandler(failing);
            }
            assertEquals(List.of("FINE call=A start Doc/DocStatus SUBMIT",
                    "FINE call=B start Doc/DocStatus reevaluate", "FINE call=C start Doc/DocStatus choose SUBMIT"),
                    lines(log));
        }
        Event started = new Event(Heard.STARTED, Optional.empty());
        Event failed = failed(CallPhase.RESOLVE, StatesWritten.NONE);
        assertEquals(List.of(started, failed, started, failed, started, failed), heard);
    }

    /**
     * A backend Error on a line the call logs once it ran, its committed line or its end or failed line, ends the
     * call: the caller receives that very Error, and so do the observers, as their one end event, never the outcome or
     * the failure the call would have returned or thrown, with the phase the call reached and what it wrote. The
     * committed line comes once every setter returned, so an Error on it reports every state written.
     */
    @Test
    void anErrorOfTheBackendOnALaterLineReachesTheObservers() {
        GraphDefinition<Doc, DocStatus, DocTransition> rejecting = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.guard(READY_GUARD,
                        (GuardContext<Doc, DocStatus, DocTransition> ctx) -> GuardResult.reject(NOT_READY)));
        GraphDefinition<Doc, DocStatus, DocTransition> throwing = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.action(REVIEW_ACTION,
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            throw new IllegalStateException(REVIEWER_UNAVAILABLE);
                        }));
        Doc committed = new Doc("1", DRAFT);
        assertEquals(List.of(failed(CallPhase.HOOK, StatesWritten.ALL)), terminalEvents(LateLine.COMMITTED,
                readable(plain()), (StateMachine<Doc, DocStatus, DocTransition> machine) ->
                        machine.execute(committed, SUBMIT)));
        assertEquals(REVIEW, committed.status());
        Doc applied = new Doc("2", DRAFT);
        assertEquals(List.of(failed(CallPhase.REACTIONS, StatesWritten.ALL)), terminalEvents(LateLine.END,
                readable(plain()), (StateMachine<Doc, DocStatus, DocTransition> machine) ->
                        machine.execute(applied, SUBMIT)));
        assertEquals(REVIEW, applied.status());
        assertEquals(List.of(failed(CallPhase.GUARD, StatesWritten.NONE)), terminalEvents(LateLine.END,
                readable(rejecting), (StateMachine<Doc, DocStatus, DocTransition> machine) ->
                        machine.execute(new Doc("3", DRAFT), SUBMIT)));
        assertEquals(List.of(failed(CallPhase.RESOLVE, StatesWritten.NONE)), terminalEvents(LateLine.END,
                readable(plain()), (StateMachine<Doc, DocStatus, DocTransition> machine) ->
                        machine.reevaluate(new Doc("4", DRAFT))));
        assertEquals(List.of(failed(CallPhase.ACTION, StatesWritten.NONE)), terminalEvents(LateLine.FAILED,
                readable(throwing), (StateMachine<Doc, DocStatus, DocTransition> machine) ->
                        machine.execute(new Doc("5", DRAFT), SUBMIT)));
        assertEquals(List.of(failed(CallPhase.RESOLVE, StatesWritten.NONE)), terminalEvents(LateLine.FAILED,
                StateMachines.from(plain())
                        .state((Doc doc) -> {
                            throw new IllegalStateException(UNREADABLE);
                        }, Doc::setStatus)
                        .identity(Doc::id),
                (StateMachine<Doc, DocStatus, DocTransition> machine) -> machine.reevaluate(new Doc("6", DRAFT))));
    }

    /**
     * The end line of a call that committed comes once its post-commit ran, in the last phase it entered: REACTIONS in
     * a registry whose graphs have no automatic edge, which runs no automatic chain, and AUTOMATIC_STEPS in one whose
     * graph has one, here SUBMIT, although the doc's chain from REVIEW makes no attempt.
     */
    @Test
    void theEndLineOfACommittedCallFailsInTheLastPhaseItEntered() {
        Doc plainDoc = new Doc("1", DRAFT);
        assertEquals(List.of(failed(CallPhase.REACTIONS, StatesWritten.ALL)), terminalEvents(LateLine.END,
                readable(plain()), (StateMachine<Doc, DocStatus, DocTransition> machine) ->
                        machine.execute(plainDoc, SUBMIT)));
        Doc automaticDoc = new Doc("2", DRAFT);
        assertEquals(List.of(failed(CallPhase.AUTOMATIC_STEPS, StatesWritten.ALL)), terminalEvents(LateLine.END,
                readable(docs(TransitionBuilder::automatic)), (StateMachine<Doc, DocStatus, DocTransition> machine) ->
                        machine.execute(automaticDoc, SUBMIT)));
        assertEquals(List.of(REVIEW, REVIEW), List.of(plainDoc.status(), automaticDoc.status()));
    }

    /** A line that a call logs once it ran, by the text that tells it from the others. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private enum LateLine {
        COMMITTED(" committed "), END(" end code="), FAILED(" failed phase=");

        private final String text;

        boolean isIn(LogRecord line) {
            return line.getMessage().contains(text);
        }
    }

    /** A new builder of the documents machine over {@code graph}, which reads and writes the status. */
    private static StateMachines.Builder<Doc, DocStatus, DocTransition> readable(
            GraphDefinition<Doc, DocStatus, DocTransition> graph) {
        return StateMachines.from(graph).state(Doc::status, Doc::setStatus).identity(Doc::id);
    }

    /**
     * Runs {@code call} on {@code machine}, in a registry with an observer, while the backend throws an Error on every
     * {@code event} line; asserts that the call throws that Error, and returns the end events the
     * observer heard.
     */
    private List<Event> terminalEvents(LateLine event, StateMachines.Builder<Doc, DocStatus, DocTransition> machine,
                                       Function<StateMachine<Doc, DocStatus, DocTransition>, Object> call) {
        Handler failing = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (event.isIn(record)) {
                    throw broken;
                }
            }

            @Override
            public void flush() { }

            @Override
            public void close() { }
        };
        List<Event> heard = new ArrayList<>();
        MachineObserver observer = new MachineObserver() {
            @Override
            public void onCompleted(MachineCall call, Outcome<?, ?, ?> outcome, Duration elapsed) {
                heard.add(new Event(Heard.COMPLETED, Optional.empty()));
            }

            @Override
            public void onFailed(MachineCall call, CallFailure failure, Duration elapsed) {
                heard.add(new Event(Heard.FAILED, Optional.of(failure)));
            }
        };
        Logger runtime = Logger.getLogger(CallLog.class.getPackageName());
        try (MachineRegistry registry = MachineRegistry.builder().add(machine).observer(observer).build();
             LibraryLog log = LibraryLog.runtime(Level.FINE)) {
            runtime.addHandler(failing);
            try {
                assertSame(broken, assertThrows(Fatal.class, () -> call.apply(registry.of(DOCS))));
            } finally {
                runtime.removeHandler(failing);
            }
            List<LogRecord> records = log.records();
            assertTrue(event.isIn(records.get(records.size() - 1)), records.toString());
        }
        return heard;
    }
}
