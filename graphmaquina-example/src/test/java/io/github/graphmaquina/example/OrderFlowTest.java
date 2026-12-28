package io.github.graphmaquina.example;

import static io.github.graphmaquina.api.OutcomeStatus.APPLIED;
import static io.github.graphmaquina.api.OutcomeStatus.IGNORED;
import static io.github.graphmaquina.example.ShopData.BATCH;
import static io.github.graphmaquina.example.ShopData.FIRST_ITEM;
import static io.github.graphmaquina.example.ShopData.ORDER_ID;
import static io.github.graphmaquina.example.ShopData.SECOND_ITEM;
import static io.github.graphmaquina.test.GraphAssertions.assertThat;
import static io.github.graphmaquina.test.GraphAssertions.captureFailure;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionStatus;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.FlowEntry;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.example.item.Item;
import io.github.graphmaquina.example.item.ItemActions;
import io.github.graphmaquina.example.item.ItemRefusal;
import io.github.graphmaquina.example.item.ItemStatus;
import io.github.graphmaquina.example.item.ItemTransition;
import io.github.graphmaquina.example.item.Items;
import io.github.graphmaquina.example.item.ItemsRuntime;
import io.github.graphmaquina.example.item.Restock;
import io.github.graphmaquina.example.order.Order;
import io.github.graphmaquina.example.order.OrderActions;
import io.github.graphmaquina.example.order.OrderActionsRefs;
import io.github.graphmaquina.example.order.OrderRefusal;
import io.github.graphmaquina.example.order.OrderStatus;
import io.github.graphmaquina.example.order.OrderTransition;
import io.github.graphmaquina.example.order.Orders;
import io.github.graphmaquina.example.order.OrdersRuntime;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.test.TransitionRecorder;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The shop's business rules, asserted through the public testing API instead of by hand. The set records the trail
 * of every call, so each outcome and each failure lists the hops its call took. It reads the system clock, so the
 * tests assert the entries of a trail and their order, never their instants.
 */
class OrderFlowTest {

    final FakeGateway gateway = new FakeGateway();
    final FakeCarrier carrier = new FakeCarrier();
    final TransitionRecorder recorder = TransitionRecorder.create();
    final ShopMachines shop = ShopMachinesRuntime
            .builder(Duration.ofSeconds(10), new OrderActions(gateway, carrier), new ItemActions())
            .observer(recorder)
            .recordTrail()
            .build();
    final Orders orders = shop.orders();
    final Items items = shop.items();

    @AfterEach
    void close() {
        shop.close();
    }

    @Test
    void happyPathShipsWhenTheLastItemIsPacked() {
        Order order = new Order(ORDER_ID);
        Item i1 = new Item(FIRST_ITEM, Optional.of(order));
        Item i2 = new Item(SECOND_ITEM, Optional.of(order));
        gateway.accept();

        assertThat(orders.pay(order)).isApplied().movedTo(OrderStatus.PAID)
                .hasEntityState(Order::status, OrderStatus.PAID);
        assertEquals(1, order.paymentAttempts());

        items.startPacking(i1);
        items.startPacking(i2);
        assertThat(items.pack(i1)).isApplied().reactions()
                .forEntity(OrdersRuntime.KEY, order).single().isDone().outcome()
                .isIgnored().hasEntityState(Order::status, OrderStatus.PAID);
        assertTrue(carrier.notified.isEmpty());

        assertThat(items.pack(i2)).isApplied().reactions()
                .forEntity(OrdersRuntime.KEY, order).single().isDone().outcome()
                .isApplied().movedTo(OrderStatus.SHIPPED)
                .hasEntityState(Order::status, OrderStatus.SHIPPED);
        assertEquals(List.of(new FakeCarrier.Shipped(ORDER_ID, OrderStatus.SHIPPED, true)),
                carrier.notified);

        recorder.assertRecorded()
                .hasSize(9)
                .hasKeysExactly(
                    OrdersRuntime.KEY,
                    OrdersRuntime.KEY,
                    ItemsRuntime.KEY,
                    OrdersRuntime.KEY,
                    ItemsRuntime.KEY,
                    OrdersRuntime.KEY,
                    ItemsRuntime.KEY,
                    OrdersRuntime.KEY,
                    ItemsRuntime.KEY)
                .hasStatusesExactly(
                    APPLIED,
                    IGNORED,
                    APPLIED,
                    IGNORED,
                    APPLIED,
                    IGNORED,
                    APPLIED,
                    APPLIED,
                    APPLIED);
    }

    @Test
    void threeDeclinesExhaustTheRetryBudget() {
        Order order = new Order(ORDER_ID);
        new Item(FIRST_ITEM, Optional.of(order));
        gateway.decline(DeclineCode.INSUFFICIENT_FUNDS).decline(DeclineCode.INSUFFICIENT_FUNDS)
                .decline(DeclineCode.DO_NOT_HONOR);

        for (int attempt = 1; attempt <= 3; attempt++) {
            assertThat(orders.pay(order)).isFailed().movedTo(OrderStatus.PAYMENT_DECLINED)
                    .hasFailureTransition(OrderTransition.PAYMENT_DECLINED)
                    .hasEntityState(Order::status, OrderStatus.PAYMENT_DECLINED);
            if (attempt < 3) {
                assertThat(orders.retry(order)).isApplied().movedTo(OrderStatus.NEW);
            }
        }
        assertThat(orders.retry(order)).isRejected().isRejectedByGuardNamed(OrderActionsRefs.RetryBudgetLeft.NAME);
        assertThat(orders.cancel(order, BATCH)).isApplied()
                .hasEntityState(Order::status, OrderStatus.CANCELLED);
        assertThat(order.items().get(0), Item::status).isIn(ItemStatus.CANCELLED);
    }

    @Test
    void gatewayIOExceptionIsADomainFailure() {
        Order order = new Order(ORDER_ID);
        IOException down = new IOException("gateway down");
        gateway.fail(down);

        assertThat(orders.pay(order)).isFailed().hasCauseSameAs(down)
                .hasEntityState(Order::status, OrderStatus.PAYMENT_DECLINED);
    }

    @Test
    void cancelFromNewCascadesToItems() {
        Order order = new Order(ORDER_ID);
        Item i1 = new Item(FIRST_ITEM, Optional.of(order));
        Item i2 = new Item(SECOND_ITEM, Optional.of(order));

        assertThat(orders.cancel(order, BATCH)).isApplied()
                .hasEntityState(Order::status, OrderStatus.CANCELLED)
                .records().hasSize(3);
        assertThat(i1, Item::status).isIn(ItemStatus.CANCELLED);
        assertThat(i2, Item::status).isIn(ItemStatus.CANCELLED);
    }

    /**
     * The order's cancel copies its batch into the flow before it cascades. Each item's restock reads it, with the
     * order the call was made for, and leaves its restock in the flow; each item's hook applies it once the call
     * committed.
     */
    @Test
    void cancelRestocksEachItemInTheBatchOnceTheCallCommits() {
        Order order = new Order(ORDER_ID);
        Item i1 = new Item(FIRST_ITEM, Optional.of(order));
        Item i2 = new Item(SECOND_ITEM, Optional.of(order));

        Outcome<Order, OrderStatus, OrderTransition> outcome = orders.cancel(order, BATCH);

        assertEquals(Optional.of(BATCH), i1.restockedIn());
        assertEquals(Optional.of(BATCH), i2.restockedIn());
        assertEquals(List.of(i1, i2), order.restocked());
        assertThat(outcome).isApplied().flow()
                .hasEntitySameAs(order)
                .hasValue(ShopFlow.CANCELLATION, BATCH)
                .hasValue(ShopFlow.restockOf(i1), new Restock(BATCH, order))
                .hasValue(ShopFlow.restockOf(i2), new Restock(BATCH, order))
                .hasKeysExactly(ShopFlow.CANCELLATION, ShopFlow.restockOf(i1), ShopFlow.restockOf(i2))
                .trail()
                .hasEntryTypesExactly(FlowEntry.Hop.class, FlowEntry.Hop.class, FlowEntry.Hop.class)
                .hasHopsExactly(OrderTransition.CANCEL, ItemTransition.CANCEL, ItemTransition.CANCEL);
        assertThat(outcome).isApplied().flow().trail().hops().forEntity(OrdersRuntime.KEY, order).single()
                .from(OrderStatus.NEW).hasTransition(OrderTransition.CANCEL).to(OrderStatus.CANCELLED);
        for (Item item : List.of(i1, i2)) {
            assertThat(outcome).isApplied().flow().trail().hops().forEntity(ItemsRuntime.KEY, item).single()
                    .from(ItemStatus.PENDING).hasTransition(ItemTransition.CANCEL).to(ItemStatus.CANCELLED);
        }
    }

    /** A cancellation names its batch: a null one is refused before the call starts, so nothing is cancelled. */
    @Test
    void aCancellationWithoutABatchIsRefusedBeforeTheCallStarts() {
        Order order = new Order(ORDER_ID);
        Item item = new Item(FIRST_ITEM, Optional.of(order));

        NullPointerException refused = assertThrows(NullPointerException.class, () -> orders.cancel(order, null));
        assertEquals("cancellationId", refused.getMessage());
        assertEquals(OrderStatus.NEW, order.status());
        assertEquals(ItemStatus.PENDING, item.status());
        assertEquals(Optional.empty(), item.restockedIn());
    }

    /**
     * COLLECT tries every item. The PACKED one has no CANCEL edge, so its element aborts; the PENDING one is
     * cancelled, and its restock stays in the flow. The aggregate then aborts the call: nothing commits, no hook runs
     * and no entity gets a restock, while the failure's flow keeps what the steps wrote.
     */
    @Test
    void cancelWithAPackedItemAbortsAndReportsTheJournal() {
        Order order = new Order(ORDER_ID);
        Item packed = new Item(FIRST_ITEM, Optional.of(order));
        Item pending = new Item(SECOND_ITEM, Optional.of(order));
        items.startPacking(packed);
        items.pack(packed);

        Throwable failure = captureFailure(() -> orders.cancel(order, BATCH));

        assertThat(failure).isCascadeAbort()
                .hasErrorCount(1).hasPhase(CallPhase.ACTION).hasStatesWritten(StatesWritten.NONE)
                .journal().hasActionsExactly(new ActionName("cancel"), new ActionName("restock"))
                .hasStatusesExactly(ActionStatus.THREW, ActionStatus.OK);
        assertThat(failure).isCascadeAbort().flow()
                .hasValue(ShopFlow.CANCELLATION, BATCH)
                .hasNoValue(ShopFlow.restockOf(packed))
                .hasValue(ShopFlow.restockOf(pending), new Restock(BATCH, order))
                .trail()
                .hasEntryTypesExactly(FlowEntry.Hop.class, FlowEntry.Hop.class, FlowEntry.Failed.class)
                .hasHopsExactly(OrderTransition.CANCEL, ItemTransition.CANCEL)
                .endsWithFailure(CallPhase.ACTION)
                .hops().forEntity(ItemsRuntime.KEY, pending).single()
                .from(ItemStatus.PENDING).hasTransition(ItemTransition.CANCEL).to(ItemStatus.CANCELLED);
        assertThat(order, Order::status).isIn(OrderStatus.NEW);
        assertThat(packed, Item::status).isIn(ItemStatus.PACKED);
        assertThat(pending, Item::status).isIn(ItemStatus.PENDING);
        assertEquals(Optional.empty(), packed.restockedIn());
        assertEquals(Optional.empty(), pending.restockedIn());
        assertEquals(List.of(), order.restocked());
    }

    /** No edge carries SHIP from NEW, so the node's policy answers and nothing else is attempted. */
    @Test
    void anIdentifierWithNoEdgeFromTheCurrentStateIsRejectedByTheNodePolicy() {
        Order order = new Order(ORDER_ID);

        assertThat(orders.ship(order)).isRejected()
                .hasReason(OrderRefusal.UNPAID)
                .hasNoTransition()
                .requestedTransition(OrderTransition.SHIP);
        assertThat(order, Order::status).isIn(OrderStatus.NEW);
    }

    /**
     * PACK is the only way an item ever reaches PACKED, and it leaves PACKING, not PENDING, whose edges are
     * START_PACKING and CANCEL. The engine still refuses PACK from PENDING, with the policy's reason, rather than
     * taking an edge that happens to be available.
     */
    @Test
    void anAbsentIdentifierIsNeverServedByTheOtherEdgeLeavingTheSameState() {
        Item item = new Item(FIRST_ITEM, Optional.empty());

        assertThat(items.pack(item)).isRejected()
                .hasReason(ItemRefusal.PACKING_FIRST)
                .hasNoTransition();
        assertThat(item, Item::status).isIn(ItemStatus.PENDING);
    }
}
