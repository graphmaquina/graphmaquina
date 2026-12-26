package io.github.graphmaquina.example.billing;

import lombok.NonNull;

/** Identifies a {@link Booking}; it prints as the text it holds. */
public record BookingId(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
