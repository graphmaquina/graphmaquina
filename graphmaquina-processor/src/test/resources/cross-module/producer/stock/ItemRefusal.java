package stock;

import io.github.graphmaquina.api.RejectionReason;

/** Why the item machine refuses a request. */
public enum ItemRefusal implements RejectionReason {
    PACKED_ONCE("an item is packed");

    private final String text;

    ItemRefusal(String text) {
        this.text = text;
    }

    @Override
    public String text() {
        return text;
    }
}
