package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;

/**
 * The names of the types the fixtures declare in the unnamed package, or have generated there, that several test files
 * use: a whole machine, and the classes whose name is also that of a package of the fixtures.
 */
final class UnnamedTypes {

    static final TypeName ORDER = new TypeName("Order");
    static final TypeName ORDER_STATUS = new TypeName("OrderStatus");
    static final TypeName ORDER_TRANSITION = new TypeName("OrderTransition");
    static final TypeName ORDERS = new TypeName("Orders");
    static final TypeName ORDERS_RUNTIME = new TypeName("OrdersRuntime");

    static final TypeName FX = new TypeName("fx");
    static final TypeName SHOP = new TypeName("shop");

    private UnnamedTypes() { }
}
