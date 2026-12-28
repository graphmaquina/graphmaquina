package io.github.graphmaquina.example.profile;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reasons the profile machine declares for its refusals: first those of its states, then those of its guards. */
@Getter
@RequiredArgsConstructor
public enum ProfileRefusal implements RejectionReason {

    DRAFT("a draft is edited until it has a name"),
    NAMED("a named profile is edited until it has an address"),
    NO_NAME("the profile has no name"),
    NO_ADDRESS("the profile has no address");

    private final String text;
}
