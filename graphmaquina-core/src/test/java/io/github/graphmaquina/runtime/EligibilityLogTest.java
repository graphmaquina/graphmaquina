package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.Billing.BookingStatus.CANCELLED;
import static io.github.graphmaquina.fixtures.Billing.BookingStatus.DEPOSIT;
import static io.github.graphmaquina.fixtures.Billing.PAYMENTS;
import static io.github.graphmaquina.fixtures.Billing.PaymentStatus.AUTHORIZING;
import static io.github.graphmaquina.fixtures.Billing.PaymentTransition.CAPTURE;
import static io.github.graphmaquina.fixtures.DocGraphs.docs;
import static io.github.graphmaquina.fixtures.DocMachines.registry;
import static io.github.graphmaquina.fixtures.DocParts.ASKS_GUARD;
import static io.github.graphmaquina.fixtures.DocParts.REMOTE_GUARD;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.LogLines.lines;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.EligibilityCheckException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.fixtures.Billing;
import io.github.graphmaquina.fixtures.Billing.Booking;
import io.github.graphmaquina.fixtures.Billing.Payment;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.LibraryLog;
import io.github.graphmaquina.fixtures.LogMark;
import io.github.graphmaquina.fixtures.SharedReasons;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The lines an eligibility check logs on the runtime logger, read through {@code java.util.logging}: at {@code FINE} a
 * {@code start} line and a verdict line, or a {@code failed} one, and at {@code FINER} the lines of the step it admits,
 * an asynchronous guard's included, all of them under {@code check=<id>} in place of {@code call=<id>}. A check is no call, so it logs no line of a
 * call, and it takes its id from the counter of the calls. A backend that fails on these lines is read in
 * {@link EligibilityLogBackendTest}.
 */
class EligibilityLogTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        TICKET_IS_SUBMITTED_OR_DECLINED("a ticket is submitted or declined"),
        TICKET_NEEDS_A_TITLE("a ticket needs a title");

        private final String text;
    }

    static final GuardName HAS_TITLE = new GuardName("hasTitle");
    static final String NO_TITLE_LIST = "no title list";

    /** The docs whose SUBMIT the guard {@link #HAS_TITLE} is asked about, each named by its id. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    enum TitledDoc {
        /** It has a title, and the guard passes it. */
        D1("d1"),
        /** It has none, and the guard rejects it. */
        D2("d2"),
        /** The guard cannot tell whether it has one, and throws. */
        D3("d3");

        private final String id;

        /** A new draft with this id. */
        Doc draft() {
            return new Doc(id, DRAFT);
        }

        private boolean is(Doc doc) {
            return doc.id().equals(id);
        }
    }

    /** States of the tickets the logs page shows. */
    enum TicketState { OPEN, REVIEW, FAILED }

    /** Identifiers of the ticket machine. */
    enum TicketTransition { SUBMIT, DECLINE }

    private static final MachineKey<Ticket, TicketState, TicketTransition> TICKETS =
            MachineKey.of(Ticket.class, TicketState.class, TicketTransition.class);

    /** A ticket of the logs page: an id, a title if it has one, and a state. */
    @Getter(AccessLevel.PACKAGE)
    static final class Ticket {

        private final String id;
        private final Optional<String> title;
        private TicketState state = TicketState.OPEN;

        /** Identified by its number, which the id writes after {@code T-}. */
        Ticket(int number, Optional<String> title) {
            this.id = "T-" + number;
            this.title = title;
        }

        void setState(TicketState state) { this.state = state; }
    }

    /**
     * The guard {@link #HAS_TITLE} of SUBMIT: it rejects the doc d2, throws for d3 and passes any other.
     */
    private static GuardResult hasTitle(GuardContext<Doc, DocStatus, DocTransition> ctx) {
        if (TitledDoc.D3.is(ctx.entity())) {
            throw new IllegalStateException(NO_TITLE_LIST);
        }
        return TitledDoc.D2.is(ctx.entity()) ? GuardResult.reject(SharedReasons.NEEDS_TITLE) : GuardResult.pass();
    }

    /** The doc graph whose SUBMIT edge has the guard {@link #HAS_TITLE}. */
    static GraphDefinition<Doc, DocStatus, DocTransition> titled() {
        return docs((TransitionBuilder<Doc, DocStatus, DocTransition> submit) ->
                submit.guard(HAS_TITLE, EligibilityLogTest::hasTitle));
    }

    /** What one check of {@code id} for {@code doc} logs at {@code level}, as {@link #lines} reads it. */
    private static List<String> logged(Level level, TitledDoc doc, DocTransition id) {
        try (MachineRegistry registry = registry(titled()); LibraryLog log = LibraryLog.runtime(level)) {
            registry.of(DOCS).eligibility(doc.draft(), id);
            return lines(log);
        }
    }

    @Test
    void debugLinesOfAnEligibleCheck() {
        assertEquals(List.of(
                "FINE check=A start Doc/DocStatus SUBMIT",
                "FINE check=A end verdict=ELIGIBLE transition=SUBMIT state=DRAFT entity=Doc/DocStatus#d1 elapsed=<us>"),
                logged(Level.FINE, TitledDoc.D1, SUBMIT));
    }

    @Test
    void debugLinesOfAGuardRejection() {
        assertEquals(List.of(
                "FINE check=A start Doc/DocStatus SUBMIT",
                "FINE check=A end verdict=INELIGIBLE transition=SUBMIT kind=GUARD guard=hasTitle state=DRAFT"
                        + " entity=Doc/DocStatus#d2 reason=\"a draft needs a title\" elapsed=<us>"),
                logged(Level.FINE, TitledDoc.D2, SUBMIT));
    }

    @Test
    void debugLinesOfARequestWithoutAnEdge() {
        assertEquals(List.of(
                "FINE check=A start Doc/DocStatus PUBLISH",
                "FINE check=A end verdict=INELIGIBLE transition=PUBLISH kind=NO_TRANSITION state=DRAFT"
                        + " entity=Doc/DocStatus#d1 reason=\"a draft is submitted or discarded\" elapsed=<us>"),
                logged(Level.FINE, TitledDoc.D1, PUBLISH));
    }

    /** A check that admits its edge, one that a guard refuses, and one that finds no edge. */
    static Stream<Arguments> checksThatAnswer() {
        return Stream.of(Arguments.of(TitledDoc.D1, SUBMIT), Arguments.of(TitledDoc.D2, SUBMIT),
                Arguments.of(TitledDoc.D1, PUBLISH));
    }

    @ParameterizedTest
    @MethodSource("checksThatAnswer")
    void traceLinesUseTheCheckPrefix(TitledDoc doc, DocTransition id) {
        List<String> trace = logged(Level.FINER, doc, id).stream()
                .filter((String line) -> line.startsWith("FINER ")).toList();
        assertFalse(trace.isEmpty());
        assertTrue(trace.stream().allMatch((String line) -> line.startsWith("FINER check=A depth=0 ")),
                trace::toString);
    }

    @Test
    void traceLinesNameTheEdgeAndTheGuards() {
        assertEquals(List.of(
                "FINE check=A start Doc/DocStatus SUBMIT",
                "FINER check=A depth=0 resolved Doc/DocStatus#d1 DRAFT -SUBMIT-> REVIEW kind=MOVE",
                "FINER check=A depth=0 guard hasTitle PASS elapsed=<us>",
                "FINE check=A end verdict=ELIGIBLE transition=SUBMIT state=DRAFT entity=Doc/DocStatus#d1 elapsed=<us>"),
                logged(Level.FINER, TitledDoc.D1, SUBMIT));
        assertEquals(List.of(
                "FINE check=A start Doc/DocStatus SUBMIT",
                "FINER check=A depth=0 resolved Doc/DocStatus#d2 DRAFT -SUBMIT-> REVIEW kind=MOVE",
                "FINER check=A depth=0 guard hasTitle REJECT reason=\"a draft needs a title\" elapsed=<us>",
                "FINE check=A end verdict=INELIGIBLE transition=SUBMIT kind=GUARD guard=hasTitle state=DRAFT"
                        + " entity=Doc/DocStatus#d2 reason=\"a draft needs a title\" elapsed=<us>"),
                logged(Level.FINER, TitledDoc.D2, SUBMIT));
    }

    /**
     * An asynchronous guard whose stage passes 20 ms later, on another thread, logs the guard line a synchronous one
     * logs, once the check waited for it.
     */
    @Test
    void traceLinesNameAnAsynchronousGuardThatPasses() {
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.asyncGuard(REMOTE_GUARD,
                        (GuardContext<Doc, DocStatus, DocTransition> ctx) -> CompletableFuture.supplyAsync(
                                GuardResult::pass, CompletableFuture.delayedExecutor(20, TimeUnit.MILLISECONDS))));
        try (MachineRegistry registry = registry(graph, Duration.ofSeconds(10));
             LibraryLog log = LibraryLog.runtime(Level.FINER)) {
            registry.of(DOCS).eligibility(TitledDoc.D1.draft(), SUBMIT);
            assertEquals(List.of(
                    "FINE check=A start Doc/DocStatus SUBMIT",
                    "FINER check=A depth=0 resolved Doc/DocStatus#d1 DRAFT -SUBMIT-> REVIEW kind=MOVE",
                    "FINER check=A depth=0 guard remote PASS elapsed=<us>",
                    "FINE check=A end verdict=ELIGIBLE transition=SUBMIT state=DRAFT entity=Doc/DocStatus#d1"
                            + " elapsed=<us>"),
                    lines(log));
        }
    }

    @Test
    void traceLinesNameARequestWithoutAnEdge() {
        assertEquals(List.of(
                "FINE check=A start Doc/DocStatus PUBLISH",
                "FINER check=A depth=0 no-edge Doc/DocStatus#d1 DRAFT PUBLISH",
                "FINE check=A end verdict=INELIGIBLE transition=PUBLISH kind=NO_TRANSITION state=DRAFT"
                        + " entity=Doc/DocStatus#d1 reason=\"a draft is submitted or discarded\" elapsed=<us>"),
                logged(Level.FINER, TitledDoc.D1, PUBLISH));
    }

    /** The lines of one check of CAPTURE for the payment p1, whose booking b1 is in {@code parent}. */
    private static List<String> loggedPayment(Billing.BookingStatus parent) {
        Payment payment = new Payment(1, AUTHORIZING);
        new Booking(1, parent).attachDeposit(payment);
        try (MachineRegistry registry = new Billing().registry(); LibraryLog log = LibraryLog.runtime(Level.FINER)) {
            registry.of(PAYMENTS).eligibility(payment, CAPTURE);
            return lines(log);
        }
    }

    @Test
    void traceLinesNameTheBindingOfASubMachine() {
        assertEquals(List.of(
                "FINE check=A start Payment/PaymentStatus CAPTURE",
                "FINER check=A depth=0 binding Payment/PaymentStatus#d1 parent=Booking/BookingStatus#b1 node=DEPOSIT",
                "FINER check=A depth=0 resolved Payment/PaymentStatus#d1 AUTHORIZING -CAPTURE-> CAPTURED kind=ACTION",
                "FINE check=A end verdict=ELIGIBLE transition=CAPTURE state=AUTHORIZING"
                        + " entity=Payment/PaymentStatus#d1 elapsed=<us>"),
                loggedPayment(DEPOSIT));
    }

    @Test
    void traceLinesNameWhyASubMachineIsDetached() {
        assertEquals(List.of(
                "FINE check=A start Payment/PaymentStatus CAPTURE",
                "FINER check=A depth=0 detached Payment/PaymentStatus#d1"
                        + " reason=\"no parent holds it in DEPOSIT or BALANCE\"",
                "FINE check=A end verdict=INELIGIBLE transition=CAPTURE kind=DETACHED state=AUTHORIZING"
                        + " entity=Payment/PaymentStatus#d1 reason=\"no parent holds it in DEPOSIT or BALANCE\""
                        + " elapsed=<us>"),
                loggedPayment(CANCELLED));
    }

    private static void assertNoLineHas(LogMark mark, List<String> lines) {
        assertFalse(lines.stream().anyMatch(mark::isIn), mark.text());
    }

    @Test
    void noCallLineIsEverLogged() {
        try (MachineRegistry registry = registry(titled()); LibraryLog log = LibraryLog.runtime(Level.FINER)) {
            StateMachine<Doc, DocStatus, DocTransition> machine = registry.of(DOCS);
            machine.eligibility(TitledDoc.D1.draft(), SUBMIT);
            machine.eligibility(TitledDoc.D2.draft(), SUBMIT);
            machine.eligibility(TitledDoc.D1.draft(), PUBLISH);
            assertThrows(EligibilityCheckException.class, () -> machine.eligibility(TitledDoc.D3.draft(), SUBMIT));
            List<String> lines = lines(log);
            assertEquals(14, lines.size(), lines::toString);
            assertNoLineHas(LogMark.CALL, lines);
            assertNoLineHas(LogMark.COMMITTED, lines);
            assertNoLineHas(LogMark.STARTED, lines);
        }
    }

    @Test
    void failedCheckLogsFailed() {
        try (MachineRegistry registry = registry(titled()); LibraryLog log = LibraryLog.runtime(Level.FINE)) {
            EligibilityCheckException error = assertThrows(EligibilityCheckException.class,
                    () -> registry.of(DOCS).eligibility(TitledDoc.D3.draft(), SUBMIT));
            assertEquals(List.of(
                    "FINE check=A start Doc/DocStatus SUBMIT",
                    "FINE check=A failed error=" + error + " elapsed=<us>"), lines(log));
        }
    }

    /** The ids that follow {@code mark} in the records of {@code log}, in order, each once. */
    private static List<Long> ids(LibraryLog log, LogMark mark) {
        Pattern pattern = Pattern.compile(mark.text() + "(\\d+)");
        List<Long> ids = new ArrayList<>();
        log.records().forEach((LogRecord record) -> {
            Matcher found = pattern.matcher(record.getMessage());
            if (found.find() && !ids.contains(Long.valueOf(found.group(1)))) {
                ids.add(Long.valueOf(found.group(1)));
            }
        });
        return ids;
    }

    @Test
    void checksAndCallsShareOneCounter() {
        try (MachineRegistry registry = registry(titled()); LibraryLog log = LibraryLog.runtime(Level.FINE)) {
            registry.of(DOCS).execute(TitledDoc.D1.draft(), SUBMIT);
            registry.of(DOCS).eligibility(TitledDoc.D1.draft(), SUBMIT);
            assertEquals(List.of(
                    "FINE call=A start Doc/DocStatus SUBMIT",
                    "FINE call=A committed Doc/DocStatus#d1 DRAFT -SUBMIT-> REVIEW depth=0",
                    "FINE call=A end code=APPLIED state=REVIEW entity=Doc/DocStatus#d1 records=1 starts=0"
                            + " reactions=0 aborted=0 automatic=0 elapsed=<us>",
                    "FINE check=B start Doc/DocStatus SUBMIT",
                    "FINE check=B end verdict=ELIGIBLE transition=SUBMIT state=DRAFT entity=Doc/DocStatus#d1"
                            + " elapsed=<us>"),
                    lines(log));
            List<Long> calls = ids(log, LogMark.CALL);
            List<Long> checks = ids(log, LogMark.CHECK);
            assertEquals(List.of(calls.get(0) + 1), checks);
        }
    }

    @Test
    void aCheckThatFindsBothLevelsOffLogsNothing() {
        try (MachineRegistry registry = registry(titled()); LibraryLog log = LibraryLog.runtime(Level.INFO)) {
            registry.of(DOCS).eligibility(TitledDoc.D1.draft(), SUBMIT);
            registry.of(DOCS).eligibility(TitledDoc.D2.draft(), SUBMIT);
            assertEquals(List.of(), log.records());
        }
    }

    @Test
    void aCheckRefusedBeforeItStartsLogsNothing() {
        try (MachineRegistry registry = registry(titled()); LibraryLog log = LibraryLog.runtime(Level.FINER)) {
            assertThrows(NullPointerException.class, () -> registry.of(DOCS).eligibility(null, SUBMIT));
            assertEquals(List.of(), log.records());
        }
    }

    @Test
    void aCheckRefusedAsReentrantLogsNothing() {
        AtomicReference<StateMachine<Doc, DocStatus, DocTransition>> machine = new AtomicReference<>();
        GraphDefinition<Doc, DocStatus, DocTransition> asking = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.guard(ASKS_GUARD,
                        (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                            machine.get().eligibility(ctx.entity(), PUBLISH);
                            return GuardResult.pass();
                        }));
        try (MachineRegistry registry = registry(asking); LibraryLog log = LibraryLog.runtime(Level.FINER)) {
            machine.set(registry.of(DOCS));
            assertThrows(TransitionAbortedException.class, () -> machine.get().execute(TitledDoc.D1.draft(), SUBMIT));
            assertFalse(log.records().isEmpty());
            assertFalse(log.records().stream().anyMatch(LogMark.CHECK::isIn));
        }
    }

    /** The ticket machine of the logs page: SUBMIT needs a title, registers the ticket and declines on failure. */
    private static MachineRegistry tickets() {
        GraphDefinition<Ticket, TicketState, TicketTransition> graph = StateGraph.define(TICKETS)
                .initial(TicketState.OPEN).terminal(TicketState.REVIEW).terminal(TicketState.FAILED)
                .statePolicy(TicketState.OPEN, Reason.TICKET_IS_SUBMITTED_OR_DECLINED)
                .transition(TicketTransition.SUBMIT, TicketState.OPEN, TicketState.REVIEW)
                    .guard(HAS_TITLE, (GuardContext<Ticket, TicketState, TicketTransition> ctx) ->
                            ctx.entity().title().isEmpty()
                                    ? GuardResult.reject(Reason.TICKET_NEEDS_A_TITLE) : GuardResult.pass())
                    .action(new ActionName("register"),
                            (TransitionContext<Ticket, TicketState, TicketTransition> ctx) ->
                            ActionOutcome.ok())
                    .onFailure(TicketTransition.DECLINE)
                    .endTransition()
                .transition(TicketTransition.DECLINE, TicketState.OPEN, TicketState.FAILED).endTransition()
                .build();
        return MachineRegistry.builder()
                .add(StateMachines.from(graph).state(Ticket::state, Ticket::setState).identity(Ticket::id))
                .build();
    }

    /** What the logs page shows: SUBMIT checked for T-1, which has a title, then for T-2, which has none. */
    private static List<String> loggedTickets(Level level) {
        try (MachineRegistry registry = tickets(); LibraryLog log = LibraryLog.runtime(level)) {
            registry.of(TICKETS).eligibility(new Ticket(1, Optional.of("Fix the login page")),
                    TicketTransition.SUBMIT);
            registry.of(TICKETS).eligibility(new Ticket(2, Optional.empty()), TicketTransition.SUBMIT);
            return lines(log);
        }
    }

    @Test
    void theDebugExampleOfTheLogsPage() {
        assertEquals(List.of(
                "FINE check=A start Ticket/TicketState SUBMIT",
                "FINE check=A end verdict=ELIGIBLE transition=SUBMIT state=OPEN entity=Ticket/TicketState#T-1"
                        + " elapsed=<us>",
                "FINE check=B start Ticket/TicketState SUBMIT",
                "FINE check=B end verdict=INELIGIBLE transition=SUBMIT kind=GUARD guard=hasTitle state=OPEN"
                        + " entity=Ticket/TicketState#T-2 reason=\"a ticket needs a title\" elapsed=<us>"),
                loggedTickets(Level.FINE));
    }

    @Test
    void theTraceExampleOfTheLogsPage() {
        assertEquals(List.of(
                "FINE check=A start Ticket/TicketState SUBMIT",
                "FINER check=A depth=0 resolved Ticket/TicketState#T-1 OPEN -SUBMIT-> REVIEW kind=ACTION",
                "FINER check=A depth=0 guard hasTitle PASS elapsed=<us>",
                "FINE check=A end verdict=ELIGIBLE transition=SUBMIT state=OPEN entity=Ticket/TicketState#T-1"
                        + " elapsed=<us>",
                "FINE check=B start Ticket/TicketState SUBMIT",
                "FINER check=B depth=0 resolved Ticket/TicketState#T-2 OPEN -SUBMIT-> REVIEW kind=ACTION",
                "FINER check=B depth=0 guard hasTitle REJECT reason=\"a ticket needs a title\" elapsed=<us>",
                "FINE check=B end verdict=INELIGIBLE transition=SUBMIT kind=GUARD guard=hasTitle state=OPEN"
                        + " entity=Ticket/TicketState#T-2 reason=\"a ticket needs a title\" elapsed=<us>"),
                loggedTickets(Level.FINER));
    }
}
