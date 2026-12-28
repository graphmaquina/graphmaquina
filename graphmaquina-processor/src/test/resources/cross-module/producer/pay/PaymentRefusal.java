package pay;

import io.github.graphmaquina.api.RejectionReason;

/** Why the payment machine refuses a request. */
public enum PaymentRefusal implements RejectionReason {
    CAPTURED_OR_DECLINED("a payment is captured or declined");

    private final String text;

    PaymentRefusal(String text) {
        this.text = text;
    }

    @Override
    public String text() {
        return text;
    }
}
