package io.github.graphmaquina.example;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Why the gateway of the shop's tests declines a charge, with the code that a card network gives it. */
@Getter
@RequiredArgsConstructor
enum DeclineCode {

    INSUFFICIENT_FUNDS("51"),
    /** The bank gives no reason. */
    DO_NOT_HONOR("05");

    private final String code;
}
