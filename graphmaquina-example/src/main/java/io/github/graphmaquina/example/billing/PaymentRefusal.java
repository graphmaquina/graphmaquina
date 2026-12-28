package io.github.graphmaquina.example.billing;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reason the payment machine declares for its refusals: what a payment that is being authorized answers. */
@Getter
@RequiredArgsConstructor
public enum PaymentRefusal implements RejectionReason {

    AUTHORIZING("an authorization is captured, declined or voided");

    private final String text;
}
