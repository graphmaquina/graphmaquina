package io.github.graphmaquina.example.loan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The hand wiring of the dependency injection page: the set built once from its collaborators, its facade handed out,
 * and the set closed by its owner.
 */
class LoanWiringTest {

    @Test
    void theWiringHandsOutTheFacadeAndClosesTheSet() {
        Loan loan = new Loan(new LoanId("w1"), LoanFlowTest.DUE);

        try (LoanWiring wiring = new LoanWiring(new FakeReservations())) {
            assertTrue(wiring.loans().returnBook(loan).isApplied());
        }

        assertEquals(LoanStatus.RETURNED, loan.status());
    }
}
