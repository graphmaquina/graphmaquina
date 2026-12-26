package io.github.graphmaquina.example.shipment;

import lombok.NonNull;

/** Identifies a {@link Shipment}; it prints as the text it holds. */
public record ShipmentId(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
