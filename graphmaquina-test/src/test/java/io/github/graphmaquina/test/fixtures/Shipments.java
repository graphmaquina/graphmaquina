package io.github.graphmaquina.test.fixtures;

import static io.github.graphmaquina.api.WatchCondition.allIn;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.MachineObserver;
import io.github.graphmaquina.api.TransitionAction;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.runtime.MachineRegistry;
import io.github.graphmaquina.runtime.StateMachines;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * Two machines joined by a watch, built with the DSL and run by a real registry: a shipment that is {@code OPEN}
 * watches its parcels, and {@code SEND} moves it to {@code SENT} once every one of them is {@code LOADED}.
 */
public final class Shipments {

    /** States of {@link Shipment}: the machine that watches. */
    public enum ShipmentStatus { OPEN, SENT }

    /** Transition identifiers of the shipment machine. */
    public enum Sending { SEND }

    /** States of {@link Parcel}: the machine that is watched. */
    public enum ParcelStatus { LOADING, LOADED }

    /** Transition identifiers of the parcel machine. */
    public enum Loading { LOAD }

    /** Owner entity; its parcels register themselves as they are built. */
    @Getter
    @AllArgsConstructor
    public static final class Shipment {

        private final EntityId id;
        private final List<Parcel> parcels = new ArrayList<>();
        private ShipmentStatus status;

        public void setStatus(ShipmentStatus status) { this.status = status; }
    }

    /** Peer entity: moving one re-evaluates its shipment. */
    @Getter
    public static final class Parcel {

        private final EntityId id;
        private final Optional<Shipment> shipment;
        private ParcelStatus status;

        public Parcel(EntityId id, ParcelStatus status, Optional<Shipment> shipment) {
            this.id = id;
            this.status = status;
            this.shipment = shipment;
            shipment.ifPresent((Shipment owner) -> owner.parcels().add(this));
        }

        public void setStatus(ParcelStatus status) { this.status = status; }
    }

    public static final MachineKey<Shipment, ShipmentStatus, Sending> SHIPMENTS =
            MachineKey.of(Shipment.class, ShipmentStatus.class, Sending.class);
    public static final MachineKey<Parcel, ParcelStatus, Loading> PARCELS =
            MachineKey.of(Parcel.class, ParcelStatus.class, Loading.class);

    private Shipments() { }

    /** Both machines, with a {@code SEND} that succeeds, reporting their calls to {@code observers}. */
    public static MachineRegistry registry(MachineObserver... observers) {
        MachineRegistry.Builder builder =
                builder((TransitionContext<Shipment, ShipmentStatus, Sending> ctx) -> ActionOutcome.ok());
        for (MachineObserver observer : observers) {
            builder.observer(observer);
        }
        return builder.build();
    }

    /** Both machines, with {@code send} as the action of {@code SEND}. */
    public static MachineRegistry registry(TransitionAction<Shipment, ShipmentStatus, Sending> send) {
        return builder(send).build();
    }

    private static MachineRegistry.Builder builder(TransitionAction<Shipment, ShipmentStatus, Sending> send) {
        GraphDefinition<Shipment, ShipmentStatus, Sending> shipments = StateGraph.define(SHIPMENTS)
                .initial(ShipmentStatus.OPEN).terminal(ShipmentStatus.SENT)
                .statePolicy(ShipmentStatus.OPEN, Policy.UNREAD.text())
                .transition(Sending.SEND, ShipmentStatus.OPEN, ShipmentStatus.SENT)
                    .action(CallbackNames.SEND_SHIPMENT_ACTION, send).endTransition()
                .watch(ShipmentStatus.OPEN, PARCELS, Shipment::parcels, Parcel::shipment)
                    .when(allIn(ParcelStatus.LOADED)).execute(Sending.SEND)
                    .endWatch()
                .build();
        GraphDefinition<Parcel, ParcelStatus, Loading> parcels = StateGraph.define(PARCELS)
                .initial(ParcelStatus.LOADING).terminal(ParcelStatus.LOADED)
                .statePolicy(ParcelStatus.LOADING, Policy.UNREAD.text())
                .transition(Loading.LOAD, ParcelStatus.LOADING, ParcelStatus.LOADED).endTransition()
                .build();
        return MachineRegistry.builder()
                .add(StateMachines.from(shipments)
                        .state(Shipment::status, Shipment::setStatus).identity(Shipment::id))
                .add(StateMachines.from(parcels)
                        .state(Parcel::status, Parcel::setStatus).identity(Parcel::id));
    }
}
