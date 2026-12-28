package io.github.graphmaquina.example.billing;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reasons the subscription machine declares for its refusals: what each state that is not terminal waits for. */
@Getter
@RequiredArgsConstructor
public enum SubscriptionRefusal implements RejectionReason {

    RENEW_FIRST("a renewal is started first"),
    RENEWAL_DECIDES("the renewal payment decides");

    private final String text;
}
