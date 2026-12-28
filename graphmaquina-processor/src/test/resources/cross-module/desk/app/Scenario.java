package app;

import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.runtime.StateMachines;
import java.time.LocalDate;
import java.util.Optional;
import loan.Loan;
import loan.LoanStatus;
import loan.LoanTransition;
import loan.Loans;
import loan.LoansRuntime;
import refusal.LoanRefusal;
import refusal.OnLoanUntil;

/**
 * Has the loan machine refuse four requests, for its guard, its {@code Reject}, a policy and its terminal state, and
 * prints what each refusal answers.
 */
public final class Scenario {

    private Scenario() {
    }

    /** Prints the refusal of a guard, of a {@code Reject}, of a policy and of the terminal state, in that order. */
    public static void main(String[] args) {
        Loans loans = new LoansRuntime(StateMachines.from(LoansRuntime.graph())
                .state(Loan::getStatus, Loan::setStatus)
                .build());
        Loan awaited = new Loan("awaited", Optional.of(LocalDate.of(2027, 1, 9)));
        print(loans.lend(awaited));
        print(loans.giveBack(awaited));
        Loan lent = new Loan("lent", Optional.empty());
        loans.lend(lent);
        print(loans.lend(lent));
        loans.giveBack(lent);
        print(loans.lend(lent));
    }

    /** Prints the kind of a refusal, its constant, the day its detail carries and its words. */
    private static void print(Outcome<Loan, LoanStatus, LoanTransition> outcome) {
        Outcome.Rejected<Loan, LoanStatus, LoanTransition> refused = outcome.asRejected().orElseThrow();
        System.out.println("refused: " + refused.kind()
                + " " + refused.reason(LoanRefusal.class)
                + " " + refused.detail(OnLoanUntil.class).map(OnLoanUntil::due)
                + " " + refused.explanation().orElseThrow());
    }
}
