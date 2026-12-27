package io.github.graphmaquina.fixtures;

/** The reasons that several test classes give when a state of the order machine, or of its items, rejects a transition. */
public final class OrderReasons {

    public static final String NEW_CHARGED = "an order is charged, declined or cancelled";
    public static final String PAID_SHIPS = "a paid order ships";
    public static final String DECLINED_RETRIED = "a declined order is retried or cancelled";
    public static final String NOT_BACK_TO_PENDING = "cannot go back to pending";
    public static final String PACKING_FIRST = "an item starts packing first";

    private OrderReasons() { }
}
