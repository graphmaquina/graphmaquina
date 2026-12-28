package loan;

import io.github.graphmaquina.annotation.GraphGuard;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import refusal.OnLoanUntil;

/** The guard host of the loan graph. */
public final class LoanGuards {

    private LoanGuards() {
    }

    /** Refuses a copy that another reader has, saying until when. */
    @GraphGuard
    public static GuardResult copyIn(GuardContext<Loan, LoanStatus, LoanTransition> context) {
        return context.entity().copyDue()
                .map(OnLoanUntil::new)
                .map(GuardResult::reject)
                .orElseGet(GuardResult::pass);
    }
}
