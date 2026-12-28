package refusal;

import io.github.graphmaquina.api.RejectionDetail;
import java.time.LocalDate;

/**
 * The copy is with another reader.
 *
 * @param due the day it comes back
 */
public record OnLoanUntil(LocalDate due) implements RejectionDetail<LoanRefusal> {

    @Override
    public LoanRefusal reason() {
        return LoanRefusal.ON_LOAN;
    }

    @Override
    public String text() {
        return reason().text() + " until " + due;
    }
}
