package io.github.graphmaquina.example.billing;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reasons the booking machine declares for its refusals: what each state that is not terminal waits for. */
@Getter
@RequiredArgsConstructor
public enum BookingRefusal implements RejectionReason {

    BOOK_FIRST("a booking is booked first"),
    DEPOSIT_DECIDES("the deposit payment decides"),
    BALANCE_DECIDES("the balance payment decides");

    private final String text;
}
