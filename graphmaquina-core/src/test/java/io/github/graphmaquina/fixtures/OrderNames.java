package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;

/**
 * The names of the order machine, each made from its constant: a test that gives a transition for a state, or a name
 * the machine lacks, does not compile.
 */
public final class OrderNames {

    public static final StateName NEW = StateName.of(OrderStatus.NEW);
    public static final StateName PAID = StateName.of(OrderStatus.PAID);
    public static final StateName PAYMENT_DECLINED = StateName.of(OrderStatus.PAYMENT_DECLINED);
    public static final StateName SHIPPED = StateName.of(OrderStatus.SHIPPED);
    public static final StateName CANCELLED = StateName.of(OrderStatus.CANCELLED);

    public static final TransitionName CHARGE = TransitionName.of(OrderTransition.CHARGE);
    public static final TransitionName DECLINE = TransitionName.of(OrderTransition.DECLINE);
    public static final TransitionName RETRY = TransitionName.of(OrderTransition.RETRY);
    public static final TransitionName SHIP = TransitionName.of(OrderTransition.SHIP);
    public static final TransitionName CANCEL = TransitionName.of(OrderTransition.CANCEL);

    private OrderNames() { }
}
