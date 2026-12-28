package book;

import io.github.graphmaquina.api.RejectionReason;

/** Why the booking machine refuses a request. */
public enum BookingRefusal implements RejectionReason {
    BOOKED_FIRST("a booking is booked first"),
    DEPOSIT_DECIDES("the deposit payment decides");

    private final String text;

    BookingRefusal(String text) {
        this.text = text;
    }

    @Override
    public String text() {
        return text;
    }
}
