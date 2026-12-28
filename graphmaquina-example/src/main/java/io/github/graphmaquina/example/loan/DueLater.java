package io.github.graphmaquina.example.loan;

import io.github.graphmaquina.api.RejectionDetail;
import java.time.Instant;
import lombok.NonNull;

/**
 * {@link LoanRefusal#NOT_DUE} with the date of the loan it refused.
 *
 * @param dueAt when the loan is due
 */
public record DueLater(@NonNull Instant dueAt) implements RejectionDetail<LoanRefusal> {

    @Override
    public LoanRefusal reason() {
        return LoanRefusal.NOT_DUE;
    }

    @Override
    public String text() {
        return "the loan is not due until " + dueAt;
    }
}
