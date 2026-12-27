package io.github.graphmaquina.example.item;

import io.github.graphmaquina.annotation.GraphProperty;
import io.github.graphmaquina.example.BatchId;
import io.github.graphmaquina.example.order.Order;
import java.util.Optional;
import lombok.Getter;
import lombok.NonNull;

/** The item's state, optionally owned by the order it belongs to, and the batch it went back to stock in. */
@Getter
public final class Item {

    @GraphProperty
    private final ItemId id;
    @GraphProperty
    private ItemStatus status = ItemStatus.PENDING;
    @GraphProperty
    private final Optional<Order> order;
    private Optional<BatchId> restockedIn = Optional.empty();

    public Item(@NonNull ItemId id, @NonNull Optional<Order> order) {
        this.id = id;
        this.order = order;
        order.ifPresent((Order owner) -> owner.attach(this));
    }

    public void setStatus(@NonNull ItemStatus status) {
        this.status = status;
    }

    /** Only called by the hook of the item's cancellation, once the call committed. */
    public void restockedIn(@NonNull BatchId batch) {
        restockedIn = Optional.of(batch);
    }

    @Override
    public String toString() {
        return "Item#" + id;
    }
}
