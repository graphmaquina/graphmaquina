package io.github.graphmaquina.example;

import io.github.graphmaquina.example.item.ItemId;
import io.github.graphmaquina.example.order.OrderId;

/** The data that the shop's tests make their calls with. */
final class ShopData {

    static final OrderId ORDER_ID = new OrderId("o1");
    static final ItemId FIRST_ITEM = new ItemId("i1");
    static final ItemId SECOND_ITEM = new ItemId("i2");

    /** The batch of a cancellation. */
    static final BatchId BATCH = new BatchId("B-7");

    private ShopData() { }
}
