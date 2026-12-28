package book;

import io.github.graphmaquina.api.RejectionReason;

/** Why the booking machine refuses a request. */
public enum BookingRefusal implements RejectionReason {
    REQUESTED_FIRST("a booking is requested first"),
    DEPOSIT_DECIDES("the deposit decides");

    private final String text;

    BookingRefusal(String text) {
        this.text = text;
    }

    @Override
    public String text() {
        return text;
    }
}
