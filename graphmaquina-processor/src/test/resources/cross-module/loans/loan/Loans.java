package loan;

import static loan.LoanStatus.LENT;
import static loan.LoanStatus.REQUESTED;
import static loan.LoanStatus.RETURNED;
import static loan.LoanTransition.GIVE_BACK;
import static loan.LoanTransition.LEND;

import io.github.graphmaquina.annotation.GenerateGraphApi;
import io.github.graphmaquina.api.Machine;
import io.github.graphmaquina.api.Outcome;
import refusal.LoanRefusal;

/** The loan machine: a requested copy is lent and comes back. Another module declares why it refuses. */
@GenerateGraphApi(reasons = LoanRefusal.class)
@LoansGraph.Definition(
    initial = REQUESTED,
    terminals = RETURNED,
    state = LoanRefs.Status.class,
    id = LoanRefs.Id.class)
@LoansGraph.StatePolicy(state = REQUESTED, otherwise = LoanRefusal.LENT_FIRST)
@LoansGraph.StatePolicy(state = LENT, otherwise = LoanRefusal.ALREADY_LENT)
@LoansGraph.Reject(from = REQUESTED, transition = GIVE_BACK, reason = LoanRefusal.NOTHING_LENT)
public interface Loans extends Machine<Loan, LoanStatus, LoanTransition> {

    @LoansGraph.Transition(id = LEND, from = REQUESTED, to = LENT, guards = LoanGuardsRefs.CopyIn.class)
    Outcome<Loan, LoanStatus, LoanTransition> lend(Loan loan);

    @LoansGraph.Transition(id = GIVE_BACK, from = LENT, to = RETURNED)
    Outcome<Loan, LoanStatus, LoanTransition> giveBack(Loan loan);
}
