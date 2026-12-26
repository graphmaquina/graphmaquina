package io.github.graphmaquina.example;

import lombok.NonNull;

/**
 * The batch that a cancellation puts an order's items back to stock in. It is a type so that the order's {@code cancel}
 * action reads the input of its own operation by class, and not any other text a call carries.
 */
public record BatchId(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
