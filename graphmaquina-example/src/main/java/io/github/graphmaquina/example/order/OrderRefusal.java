package io.github.graphmaquina.example.order;

import io.github.graphmaquina.api.RejectionReason;
import java.util.OptionalInt;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The reasons the order machine declares for its refusals: first those of its states, then those of its guards. The
 * one for the charge attempts holds how many an order may make, which its text says and its guard reads. That limit is
 * the same for every order, so it fits in the constant, the one object that every refusal shares; what changes from one
 * refusal to the next never goes in its fields, but in a {@link io.github.graphmaquina.api.RejectionDetail}.
 */
@Getter
@RequiredArgsConstructor
public enum OrderRefusal implements RejectionReason {

    UNPAID("cannot ship without payment"),
    REFUND_REQUIRED("money was charged: requires a refund"),
    RETRY_FIRST("go back to NEW to retry the charge"),
    ALREADY_SHIPPED("a shipment cannot be undone"),
    CANCELLED("cancelled is final"),
    CHARGE_ATTEMPTS_EXHAUSTED("exhausted the ", 3, " charge attempts"),
    ITEMS_UNPACKED("there are unpacked items");

    private final String text;
    /** The limit the reason is about; empty for a reason that is about none. */
    private final OptionalInt limit;

    OrderRefusal(String text) {
        this(text, OptionalInt.empty());
    }

    OrderRefusal(String prefix, int limit, String suffix) {
        this(prefix + limit + suffix, OptionalInt.of(limit));
    }
}
