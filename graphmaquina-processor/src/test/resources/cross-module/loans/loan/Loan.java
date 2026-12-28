package loan;

import io.github.graphmaquina.annotation.GraphProperty;
import java.time.LocalDate;
import java.util.Optional;

/** The request of one copy, which another reader may still have. */
public final class Loan {

    @GraphProperty
    private final String id;

    @GraphProperty
    private LoanStatus status = LoanStatus.REQUESTED;

    private final Optional<LocalDate> copyDue;

    /** The request {@code id} of a copy that comes back on {@code copyDue}, empty when it is on the shelf. */
    public Loan(String id, Optional<LocalDate> copyDue) {
        this.id = id;
        this.copyDue = copyDue;
    }

    public String getId() {
        return id;
    }

    public LoanStatus getStatus() {
        return status;
    }

    public void setStatus(LoanStatus value) {
        status = value;
    }

    public Optional<LocalDate> copyDue() {
        return copyDue;
    }
}
