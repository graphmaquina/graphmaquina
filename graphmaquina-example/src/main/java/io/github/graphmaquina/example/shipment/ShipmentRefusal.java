package io.github.graphmaquina.example.shipment;

import io.github.graphmaquina.api.RejectionReason;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The reasons the shipment machine declares for its refusals: first those of its states, then those of its guards. */
@Getter
@RequiredArgsConstructor
public enum ShipmentRefusal implements RejectionReason {

    IN_TRANSIT("a shipment in transit is delivered or returned"),
    DELIVERED("the shipment was delivered"),
    RETURNED("the shipment went back to its sender"),
    NO_DELIVERY_REPORTED("the carrier reported no delivery"),
    NO_RETURN_REPORTED("the carrier reported no return");

    private final String text;
}
