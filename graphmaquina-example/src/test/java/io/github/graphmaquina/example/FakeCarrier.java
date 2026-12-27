package io.github.graphmaquina.example;

import io.github.graphmaquina.example.order.Carrier;
import io.github.graphmaquina.example.order.Order;
import io.github.graphmaquina.example.order.OrderId;
import io.github.graphmaquina.example.order.OrderStatus;
import java.util.ArrayList;
import java.util.List;

/** Records each shipment it is told of. */
final class FakeCarrier implements Carrier {

    /**
     * A shipment: the order, the state it had when the carrier was told, which is SHIPPED because the hook runs after
     * the commit, and whether the shipment ended the order's flow.
     */
    record Shipped(OrderId order, OrderStatus status, boolean orderClosed) { }

    final List<Shipped> notified = new ArrayList<>();

    @Override
    public void shipped(Order order, boolean orderClosed) {
        notified.add(new Shipped(order.id(), order.status(), orderClosed));
    }
}
