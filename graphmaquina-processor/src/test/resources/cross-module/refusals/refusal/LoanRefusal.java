package refusal;

import io.github.graphmaquina.api.RejectionReason;

/** Why the loan machine refuses a request. */
public enum LoanRefusal implements RejectionReason {
    LENT_FIRST("a requested copy is lent first"),
    ALREADY_LENT("the copy is already lent"),
    NOTHING_LENT("nothing was lent yet"),
    ON_LOAN("the copy is on loan");

    private final String text;

    LoanRefusal(String text) {
        this.text = text;
    }

    @Override
    public String text() {
        return text;
    }
}
