package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docs;
import static io.github.graphmaquina.fixtures.DocMachines.registry;
import static io.github.graphmaquina.fixtures.DocParts.WAITS_GUARD;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.runtime.EligibilityLogTest.HAS_TITLE;
import static io.github.graphmaquina.runtime.EligibilityLogTest.NEEDS_TITLE;
import static io.github.graphmaquina.runtime.EligibilityLogTest.NO_TITLE_LIST;
import static io.github.graphmaquina.runtime.EligibilityLogTest.titled;
import static io.github.graphmaquina.runtime.GivenReasons.DISK_FULL;
import static io.github.graphmaquina.runtime.GivenReasons.HANDLER_INVARIANT;
import static io.github.graphmaquina.runtime.GivenReasons.STOPPED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.EligibilityCheckException;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.Fatal;
import io.github.graphmaquina.fixtures.LibraryLog;
import io.github.graphmaquina.fixtures.LogMark;
import io.github.graphmaquina.fixtures.Sneaky;
import io.github.graphmaquina.internal.EngineReason;
import io.github.graphmaquina.runtime.EligibilityLogTest.TitledDoc;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The lines of an eligibility check when the backend that writes them throws, read through {@code java.util.logging}
 * at {@code FINER}. A backend that throws a RuntimeException, or a checked exception other than an
 * InterruptedException, loses the line and changes neither the verdict nor the failure of a check, on whichever line it
 * throws, the last guard's line included; an InterruptedException loses it too but interrupts the thread again, so
 * that a later wait of the check fails as interrupted; one that throws an Error ends the check with that very Error,
 * whatever line it throws on, and no line follows it. The verdict line and the failed line are logged once the check
 * released its reentrancy marker, so a backend may ask for a check from them.
 */
class EligibilityLogBackendTest {

    /** A handler that runs {@code onPublish} for each record and has nothing else to do. */
    private static Handler handler(Consumer<LogRecord> onPublish) {
        return new Handler() {
            @Override
            public void publish(LogRecord record) {
                onPublish.accept(record);
            }

            @Override
            public void flush() { }

            @Override
            public void close() { }
        };
    }

    /** A doc and the registry whose doc machine a check asks about it. */
    private record Scene(MachineRegistry registry, Doc doc) {

        Eligibility<Doc, DocStatus, DocTransition> check() {
            return registry.of(DOCS).eligibility(doc, SUBMIT);
        }
    }

    /**
     * {@link #run(MachineRegistry, Handler, TitledDoc, Consumer)} on a registry of the doc machine whose SUBMIT edge
     * has the guard {@code hasTitle}.
     */
    private static List<LogRecord> run(Handler failing, TitledDoc doc, Consumer<Scene> check) {
        try (MachineRegistry registry = registry(titled())) {
            return run(registry, failing, doc, check);
        }
    }

    /**
     * Runs {@code check} for {@code doc} on {@code registry} while {@code failing} is a handler of the
     * runtime logger, after the capture's own, so the capture sees every line the backend throws on. Returns the
     * records of that run.
     */
    private static List<LogRecord> run(MachineRegistry registry, Handler failing, TitledDoc doc,
                                       Consumer<Scene> check) {
        Logger runtime = Logger.getLogger(CallLog.class.getPackageName());
        try (LibraryLog log = LibraryLog.runtime(Level.FINER)) {
            runtime.addHandler(failing);
            try {
                check.accept(new Scene(registry, doc.draft()));
            } finally {
                runtime.removeHandler(failing);
            }
            return log.records();
        }
    }

    /** A handler that throws a RuntimeException for every record. */
    private static Handler diskFull() {
        return handler((LogRecord record) -> {
            throw new IllegalStateException(DISK_FULL);
        });
    }

    @Test
    void aBackendThatThrowsARuntimeExceptionNeverChangesTheVerdict() {
        List<LogRecord> records = run(diskFull(), TitledDoc.D1, (Scene scene) ->
                assertEquals(new Eligibility.Eligible<>(scene.doc(), DRAFT, SUBMIT), scene.check()));
        assertEquals(4, records.size());
    }

    @Test
    void aBackendThatThrowsARuntimeExceptionNeverChangesARejection() {
        run(diskFull(), TitledDoc.D2, (Scene scene) ->
                assertEquals(new Eligibility.Ineligible<>(scene.doc(), DRAFT, SUBMIT, EngineReason.of(NEEDS_TITLE),
                        Optional.empty(), RejectionKind.GUARD, Optional.of(HAS_TITLE)), scene.check()));
    }

    @Test
    void aBackendThatThrowsARuntimeExceptionNeverChangesAFailure() {
        run(diskFull(), TitledDoc.D3, (Scene scene) -> {
            EligibilityCheckException error = assertThrows(EligibilityCheckException.class, scene::check);
            assertEquals(Optional.of(HAS_TITLE), error.guard());
            assertEquals(NO_TITLE_LIST, error.getCause().getMessage());
        });
    }

    /** A handler that throws {@code thrown}, whatever its type, on each line that has the mark {@code line}. */
    private static Handler sneaking(Throwable thrown, LogMark line) {
        return handler((LogRecord record) -> {
            if (line.isIn(record)) {
                throw Sneaky.raise(thrown);
            }
        });
    }

    @Test
    void aBackendThatThrowsACheckedExceptionNeverChangesTheVerdict() {
        List<LogRecord> records = run(sneaking(new IOException(DISK_FULL), LogMark.CHECK), TitledDoc.D1,
                (Scene scene) -> assertEquals(new Eligibility.Eligible<>(scene.doc(), DRAFT, SUBMIT), scene.check()));
        assertEquals(4, records.size());
    }

    @Test
    void aBackendThatThrowsACheckedExceptionNeverChangesAFailure() {
        run(sneaking(new IOException(DISK_FULL), LogMark.CHECK), TitledDoc.D3, (Scene scene) -> {
            EligibilityCheckException error = assertThrows(EligibilityCheckException.class, scene::check);
            assertEquals(Optional.of(HAS_TITLE), error.guard());
            assertEquals(NO_TITLE_LIST, error.getCause().getMessage());
        });
    }

    /** A doc graph whose SUBMIT edge has the asynchronous guard {@code waits}, which never completes its stage. */
    private static GraphDefinition<Doc, DocStatus, DocTransition> waiting() {
        return docs((TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.asyncGuard(WAITS_GUARD,
                (GuardContext<Doc, DocStatus, DocTransition> ctx) -> new CompletableFuture<GuardResult>()));
    }

    /**
     * An InterruptedException of the backend loses its line but interrupts the thread again, as for a call: the wait
     * of the check for its asynchronous guard then ends as interrupted, and the check fails with that
     * InterruptedException as the cause. The test clears the thread's flag.
     */
    @Test
    void anInterruptedExceptionOfTheBackendInterruptsTheThreadAgain() {
        try (MachineRegistry registry = registry(waiting(), Duration.ofSeconds(10))) {
            run(registry, sneaking(new InterruptedException(STOPPED), LogMark.START), TitledDoc.D1, (Scene scene) -> {
                EligibilityCheckException error;
                boolean interrupted;
                try {
                    error = assertThrows(EligibilityCheckException.class, scene::check);
                } finally {
                    interrupted = Thread.interrupted();
                }
                assertTrue(interrupted);
                assertInstanceOf(InterruptedException.class, error.getCause());
                assertEquals(Optional.of(WAITS_GUARD), error.guard());
            });
        }
    }

    /**
     * A handler that, the first time it sees a line that has the mark {@code line}, asks for a check of d1 on
     * {@code registry}'s doc machine, and keeps the answer, or what refused it.
     */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    private static final class Reentering {

        private final MachineRegistry registry;
        private final LogMark line;
        private final AtomicBoolean entered = new AtomicBoolean();
        private final AtomicReference<Object> result = new AtomicReference<>();

        Handler handler() {
            return EligibilityLogBackendTest.handler((LogRecord record) -> {
                if (line.isIn(record) && entered.compareAndSet(false, true)) {
                    result.set(attempt());
                }
            });
        }

        private Object attempt() {
            try {
                return registry.of(DOCS).eligibility(TitledDoc.D1.draft(), SUBMIT);
            } catch (RuntimeException refused) {
                return refused;
            }
        }

        Object result() {
            return result.get();
        }
    }

    /** The verdict line comes after the marker is released: a check asked for from it is not refused as reentrant. */
    @Test
    void theVerdictLineIsLoggedOnceTheMarkerIsReleased() {
        try (MachineRegistry registry = registry(titled())) {
            Reentering reentering = new Reentering(registry, LogMark.VERDICT);
            run(registry, reentering.handler(), TitledDoc.D1, Scene::check);
            assertInstanceOf(Eligibility.Eligible.class, reentering.result());
        }
    }

    /** The failed line comes after the marker is released, as the verdict line does. */
    @Test
    void theFailedLineIsLoggedOnceTheMarkerIsReleased() {
        try (MachineRegistry registry = registry(titled())) {
            Reentering reentering = new Reentering(registry, LogMark.CHECK_FAILED);
            run(registry, reentering.handler(), TitledDoc.D3, (Scene scene) ->
                    assertThrows(EligibilityCheckException.class, scene::check));
            assertInstanceOf(Eligibility.Eligible.class, reentering.result());
        }
    }

    /** Each line whose logging breaks, with the doc that is checked and how many lines are logged up to that one. */
    static Stream<Arguments> brokenLines() {
        return Stream.of(Arguments.of(LogMark.START, TitledDoc.D1, 1), Arguments.of(LogMark.GUARD, TitledDoc.D1, 3),
                Arguments.of(LogMark.END, TitledDoc.D1, 4), Arguments.of(LogMark.FAILED, TitledDoc.D3, 3));
    }

    /**
     * An Error of the backend ends the check with that very Error, on its start line, on the line of its guard, on
     * its verdict line and on the failed line of a check that throws; the lines logged up to it stay, and none
     * follows it.
     */
    @ParameterizedTest
    @MethodSource("brokenLines")
    void aBackendErrorPropagatesAsItself(LogMark line, TitledDoc doc, int logged) {
        Fatal broken = new Fatal(HANDLER_INVARIANT);
        Handler failing = handler((LogRecord record) -> {
            if (line.isIn(record)) {
                throw broken;
            }
        });
        List<LogRecord> records = run(failing, doc, (Scene scene) ->
                assertSame(broken, assertThrows(Fatal.class, scene::check)));
        assertEquals(logged, records.size());
    }
}
