package io.github.graphmaquina.example.order;

import lombok.NonNull;

/** Identifies an {@link Order}; it prints as the text it holds. */
public record OrderId(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
