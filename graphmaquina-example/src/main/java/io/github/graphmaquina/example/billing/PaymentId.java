package io.github.graphmaquina.example.billing;

import lombok.NonNull;

/** Identifies a {@link Payment}; it prints as the text it holds. */
public record PaymentId(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
