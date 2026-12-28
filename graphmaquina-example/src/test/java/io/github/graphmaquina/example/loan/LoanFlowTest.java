package io.github.graphmaquina.example.loan;

import static io.github.graphmaquina.example.loan.LoanStatus.BORROWED;
import static io.github.graphmaquina.example.loan.LoanStatus.LOST;
import static io.github.graphmaquina.example.loan.LoanStatus.OVERDUE;
import static io.github.graphmaquina.example.loan.LoanStatus.RETURNED;
import static io.github.graphmaquina.example.loan.LoanTransition.REPORT_LOST;
import static io.github.graphmaquina.example.loan.LoanTransition.REQUEST_EXTENSION;
import static io.github.graphmaquina.example.loan.LoanTransition.RETURN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.runtime.StateMachines;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The loan machine of the guide pages on edge kinds and guard evidence: a borrower asks whether an extension would be
 * granted through the gate's check, which reads the reservations service once for its two guards and lets that
 * service's failure reach the caller as itself; the set's clock decides when a loan is past due, and the refusal of one
 * that is not due carries its date; the borrower is advised by the constant of a refusal; a loss is reported by another
 * system, so the machine never takes it; and the selector runs a return.
 */
class LoanFlowTest {

    /** What a borrower whose loan cannot be extended does with the book. */
    private enum Advice { KEEP_UNTIL_DUE, RETURN_NOW, NOTHING_TO_DO }

    /** When every loan of these tests is due. */
    static final Instant DUE = Instant.parse("2026-12-01T00:00:00Z");

    private final FakeReservations reservations = new FakeReservations();
    private LoanMachines machines = machinesAt(DUE.minusSeconds(3600));

    private LoanMachines machinesAt(Instant now) {
        return LoanMachinesRuntime.builder(new LoanGuards(reservations)).clock(InstantSource.fixed(now)).build();
    }

    @AfterEach
    void close() {
        machines.close();
    }

    @Test
    void theGateIsCheckedNotExecuted() {
        Loans loans = machines.loans();
        Loan loan = new Loan(new LoanId("l1"), DUE);

        assertTrue(loans.canRequestExtension(loan).isEligible());
        assertThrows(IllegalArgumentException.class, () -> loans.execute(loan, REQUEST_EXTENSION));
        assertEquals(BORROWED, loan.status());
    }

    /** Both reservation guards run, the second refusing, and the service answered once for the two of them. */
    @Test
    void theReservationsAreReadOnce() {
        reservations.answer = new ReservationSummary(0, true);

        Eligibility.Ineligible<Loan, LoanStatus, LoanTransition> refused =
                machines.loans().canRequestExtension(new Loan(new LoanId("l2"), DUE)).asIneligible().orElseThrow();

        assertEquals(LoanRefusal.HELD_FOR_COURSE, refused.reason());
        assertEquals(1, reservations.calls());
    }

    @Test
    void anUnavailableReservationsServiceReachesTheCallerAsItself() {
        reservations.down = true;

        ReservationsUnavailable thrown = assertThrows(ReservationsUnavailable.class,
                () -> machines.loans().canRequestExtension(new Loan(new LoanId("l3"), DUE)));

        assertEquals("the reservations service is down", thrown.getMessage());
    }

    @Test
    void markOverdueUsesTheSetsClock() {
        Loan loan = new Loan(new LoanId("l4"), DUE);

        assertEquals(RejectionKind.GUARD, machines.loans().markOverdue(loan).asRejected().orElseThrow().kind());
        machines.close();
        machines = machinesAt(DUE.plusSeconds(3600));

        assertTrue(machines.loans().markOverdue(loan).isApplied());
        assertEquals(OVERDUE, loan.status());
    }

    /** The refusal names its constant, carries the date the loan is due and words the two together. */
    @Test
    void aLoanThatIsNotDueIsRefusedWithItsDueDate() {
        Outcome.Rejected<Loan, LoanStatus, LoanTransition> refused =
                machines.loans().markOverdue(new Loan(new LoanId("l8"), DUE)).asRejected().orElseThrow();

        assertEquals(Optional.of(LoanRefusal.NOT_DUE), refused.reason(LoanRefusal.class));
        assertEquals(Optional.of(DUE), refused.detail(DueLater.class).map(DueLater::dueAt));
        assertEquals(Optional.of("the loan is not due until 2026-12-01T00:00:00Z"), refused.explanation());
    }

    /** The caller reads no text: it decides on the constant, whether a guard or the policy of a state gave it. */
    @Test
    void theBorrowerIsAdvisedByTheRefusalOfAnExtension() {
        Loan borrowed = new Loan(new LoanId("l9"), DUE);
        Loan overdue = new Loan(new LoanId("l10"), DUE);
        overdue.setStatus(OVERDUE);
        Loan returned = new Loan(new LoanId("l11"), DUE);
        returned.setStatus(RETURNED);
        reservations.answer = new ReservationSummary(1, false);

        assertEquals(Advice.KEEP_UNTIL_DUE, adviceOnExtending(borrowed));
        assertEquals(Advice.RETURN_NOW, adviceOnExtending(overdue));
        assertEquals(Advice.NOTHING_TO_DO, adviceOnExtending(returned));
    }

    private Advice adviceOnExtending(Loan loan) {
        LoanRefusal refusal = machines.loans().canRequestExtension(loan).asIneligible().orElseThrow()
                .reason(LoanRefusal.class).orElseThrow();
        return switch (refusal) {
            case READER_WAITING, HELD_FOR_COURSE, BORROWED, NOT_DUE -> Advice.KEEP_UNTIL_DUE;
            case PAST_DUE, OVERDUE -> Advice.RETURN_NOW;
            case CLOSED -> Advice.NOTHING_TO_DO;
        };
    }

    @Test
    void lostIsReachedOnlyFromOutside() {
        StateMachine<Loan, LoanStatus, LoanTransition> machine =
                StateMachines.from(LoansRuntime.graph(new LoanGuards(reservations)))
                        .state(Loan::status, Loan::setStatus).identity(Loan::id).build();
        Loan borrowed = new Loan(new LoanId("l5"), DUE);
        Loan lost = new Loan(new LoanId("l6"), DUE);
        lost.setStatus(LOST);

        Outcome.Rejected<Loan, LoanStatus, LoanTransition> reported =
                machine.execute(borrowed, REPORT_LOST).asRejected().orElseThrow();
        Outcome.Rejected<Loan, LoanStatus, LoanTransition> closed =
                machines.loans().returnBook(lost).asRejected().orElseThrow();

        assertEquals(RejectionKind.NO_TRANSITION, reported.kind());
        assertEquals(LoanRefusal.BORROWED, reported.reason());
        assertEquals(LoanRefusal.CLOSED, closed.reason());
    }

    @Test
    void theSelectorRunsReturn() {
        Loan loan = new Loan(new LoanId("l7"), DUE);

        Outcome<Loan, LoanStatus, LoanTransition> outcome = machines.loans().execute(loan, RETURN);

        assertTrue(outcome.isApplied());
        assertSame(RETURNED, loan.status());
    }
}
