package io.github.graphmaquina.example.billing;

import lombok.NonNull;

/** Identifies a {@link Subscription}; it prints as the text it holds. */
public record SubscriptionId(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
