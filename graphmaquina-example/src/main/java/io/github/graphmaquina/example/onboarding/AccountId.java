package io.github.graphmaquina.example.onboarding;

import lombok.NonNull;

/** Identifies an {@link Account}; it prints as the text it holds. */
public record AccountId(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
