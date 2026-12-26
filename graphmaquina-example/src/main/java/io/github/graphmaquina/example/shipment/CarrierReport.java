package io.github.graphmaquina.example.shipment;

import lombok.NonNull;

/** A carrier's report about a shipment: the input of the shipment's choice, which the guards of its candidates read. */
public record CarrierReport(@NonNull CarrierEvent event) { }
