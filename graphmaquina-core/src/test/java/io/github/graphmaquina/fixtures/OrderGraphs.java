package io.github.graphmaquina.fixtures;

import static io.github.graphmaquina.api.WatchCondition.allIn;
import static io.github.graphmaquina.fixtures.Keys.ITEMS;
import static io.github.graphmaquina.fixtures.Keys.ORDERS;

import io.github.graphmaquina.api.AsyncTransitionAction;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.TransitionAction;
import io.github.graphmaquina.api.TransitionGuard;
import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;
import java.io.IOException;
import java.time.Duration;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Graph definitions of the order and item fixture machines, with the actions and guards supplied by the caller.
 * {@code order} watches its items from PAID and executes SHIP when all of them are PACKED, {@code orderWithoutWatch}
 * leaves that watch out, and the item graph declares no watch.
 */
public final class OrderGraphs {

    /** The reasons of the policies of the machines of this fixture. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        CANNOT_SHIP_WITHOUT_PAYMENT("cannot ship without payment"),
        MONEY_WAS_CHARGED_REQUIRES_A_REFUND("money was charged: requires a refund"),
        GO_BACK_TO_NEW_TO_RETRY_THE_CHARGE("go back to NEW to retry the charge"),
        ITEM_IS_PACKED_BY_GOING_THROUGH_PACKING("an item is packed by going through PACKING");

        private final String text;
    }

    public static final ActionName SHIP_ORDER = new ActionName("ShipOrder");
    public static final ActionName CANCEL_ORDER = new ActionName("CancelOrder");
    public static final ActionName PACK_ITEM = new ActionName("PackItem");
    private static final GuardName RETRY_BUDGET_LEFT = new GuardName("RetryBudgetLeft");

    private OrderGraphs() { }

    public static GraphDefinition<Order, OrderStatus, OrderTransition> order(
            AsyncTransitionAction<Order, OrderStatus, OrderTransition> chargeCard,
            TransitionAction<Order, OrderStatus, OrderTransition> shipOrder,
            TransitionAction<Order, OrderStatus, OrderTransition> cancelOrder,
            TransitionGuard<Order, OrderStatus, OrderTransition> retryBudgetLeft,
            TransitionGuard<Order, OrderStatus, OrderTransition> allItemsPacked) {
        return orderHead(chargeCard, shipOrder, cancelOrder, retryBudgetLeft, allItemsPacked)
                .watch(OrderStatus.PAID, ITEMS, Order::items, Item::order)
                    .when(allIn(ItemStatus.PACKED)).execute(OrderTransition.SHIP)
                    .endWatch()
                .build();
    }

    /** Same machine without the watch on PAID: a registry with only Order must still build. */
    public static GraphDefinition<Order, OrderStatus, OrderTransition> orderWithoutWatch(
            AsyncTransitionAction<Order, OrderStatus, OrderTransition> chargeCard,
            TransitionAction<Order, OrderStatus, OrderTransition> shipOrder,
            TransitionAction<Order, OrderStatus, OrderTransition> cancelOrder,
            TransitionGuard<Order, OrderStatus, OrderTransition> retryBudgetLeft,
            TransitionGuard<Order, OrderStatus, OrderTransition> allItemsPacked) {
        return orderHead(chargeCard, shipOrder, cancelOrder, retryBudgetLeft, allItemsPacked).build();
    }

    private static GraphBuilder<Order, OrderStatus, OrderTransition> orderHead(
            AsyncTransitionAction<Order, OrderStatus, OrderTransition> chargeCard,
            TransitionAction<Order, OrderStatus, OrderTransition> shipOrder,
            TransitionAction<Order, OrderStatus, OrderTransition> cancelOrder,
            TransitionGuard<Order, OrderStatus, OrderTransition> retryBudgetLeft,
            TransitionGuard<Order, OrderStatus, OrderTransition> allItemsPacked) {
        return StateGraph.define(ORDERS)
                .initial(OrderStatus.NEW)
                .terminal(OrderStatus.SHIPPED)
                .terminal(OrderStatus.CANCELLED)
                .allowsCycle(OrderStatus.PAYMENT_DECLINED)
                .statePolicy(OrderStatus.NEW, Reason.CANNOT_SHIP_WITHOUT_PAYMENT)
                .statePolicy(OrderStatus.PAID, Reason.MONEY_WAS_CHARGED_REQUIRES_A_REFUND)
                .statePolicy(OrderStatus.PAYMENT_DECLINED, Reason.GO_BACK_TO_NEW_TO_RETRY_THE_CHARGE)
                .transition(OrderTransition.CHARGE, OrderStatus.NEW, OrderStatus.PAID)
                    .asyncAction(new ActionName("ChargeCard"), chargeCard).timeout(Duration.ofSeconds(5))
                    .guard(RETRY_BUDGET_LEFT, retryBudgetLeft)
                    .onFailure(OrderTransition.DECLINE).failsOn(IOException.class)
                    .endTransition()
                .transition(OrderTransition.DECLINE, OrderStatus.NEW, OrderStatus.PAYMENT_DECLINED).endTransition()
                .transition(OrderTransition.CANCEL, OrderStatus.NEW, OrderStatus.CANCELLED)
                    .action(CANCEL_ORDER, cancelOrder).endTransition()
                .transition(OrderTransition.SHIP, OrderStatus.PAID, OrderStatus.SHIPPED)
                    .action(SHIP_ORDER, shipOrder)
                    .guard(new GuardName("AllItemsPacked"), allItemsPacked).endTransition()
                .transition(OrderTransition.RETRY, OrderStatus.PAYMENT_DECLINED, OrderStatus.NEW)
                    .guard(RETRY_BUDGET_LEFT, retryBudgetLeft).endTransition()
                .transition(OrderTransition.CANCEL, OrderStatus.PAYMENT_DECLINED, OrderStatus.CANCELLED)
                    .action(CANCEL_ORDER, cancelOrder).endTransition();
    }

    public static GraphDefinition<Item, ItemStatus, ItemTransition> item(
            TransitionAction<Item, ItemStatus, ItemTransition> packItem) {
        return StateGraph.define(ITEMS)
                .initial(ItemStatus.PENDING)
                .terminal(ItemStatus.PACKED)
                .terminal(ItemStatus.CANCELLED)
                .statePolicy(ItemStatus.PENDING, Reason.ITEM_IS_PACKED_BY_GOING_THROUGH_PACKING)
                .statePolicy(ItemStatus.PACKING, OrderReasons.NOT_BACK_TO_PENDING)
                .transition(ItemTransition.START_PACKING, ItemStatus.PENDING, ItemStatus.PACKING).endTransition()
                .transition(ItemTransition.CANCEL, ItemStatus.PENDING, ItemStatus.CANCELLED).endTransition()
                .transition(ItemTransition.PACK, ItemStatus.PACKING, ItemStatus.PACKED)
                    .action(PACK_ITEM, packItem).endTransition()
                .transition(ItemTransition.CANCEL, ItemStatus.PACKING, ItemStatus.CANCELLED).endTransition()
                .build();
    }
}
