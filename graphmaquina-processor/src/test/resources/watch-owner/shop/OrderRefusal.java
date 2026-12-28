package shop;

import io.github.graphmaquina.api.RejectionReason;

/** Why the order machine refuses a request. */
public enum OrderRefusal implements RejectionReason {
    PAID_FIRST("an order is paid first"),
    WAITS_FOR_ITEMS("a paid order waits for its items");

    private final String text;

    OrderRefusal(String text) {
        this.text = text;
    }

    @Override
    public String text() {
        return text;
    }
}
