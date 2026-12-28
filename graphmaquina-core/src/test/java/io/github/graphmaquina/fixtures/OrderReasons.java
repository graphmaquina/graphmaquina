package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reasons that several test classes give when a state of the order machine, or of its items, rejects a transition. */
@Getter
@RequiredArgsConstructor
public enum OrderReasons implements RejectionReason {
    NEW_CHARGED("an order is charged, declined or cancelled"),
    PAID_SHIPS("a paid order ships"),
    DECLINED_RETRIED("a declined order is retried or cancelled"),
    NOT_BACK_TO_PENDING("cannot go back to pending"),
    PACKING_FIRST("an item starts packing first");

    private final String text;
}
