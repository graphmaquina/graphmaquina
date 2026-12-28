package io.github.graphmaquina.example.onboarding;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reasons the account machine declares for its refusals: first those of its states, then those of its guards. */
@Getter
@RequiredArgsConstructor
public enum AccountRefusal implements RejectionReason {

    NEW("a new account sets its password"),
    PASSWORD_SET("an account completes its personal info"),
    INFO_SET("an account completes its address"),
    ADDRESS_SET("an account is activated"),
    FLAGGED("a flagged account is reviewed"),
    REVIEW("a reviewed account is closed"),
    INFO_INCOMPLETE("personal info is incomplete"),
    ADDRESS_INCOMPLETE("address is incomplete"),
    NOT_PREMIUM("the account is not premium");

    private final String text;
}
