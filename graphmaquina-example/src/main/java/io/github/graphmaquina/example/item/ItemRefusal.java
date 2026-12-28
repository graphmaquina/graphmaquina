package io.github.graphmaquina.example.item;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reasons the item machine declares for its refusals: what a pending item and one being packed answer. */
@Getter
@RequiredArgsConstructor
public enum ItemRefusal implements RejectionReason {

    PACKING_FIRST("an item is packed by going through PACKING"),
    NOT_BACK_TO_PENDING("cannot go back to pending");

    private final String text;
}
