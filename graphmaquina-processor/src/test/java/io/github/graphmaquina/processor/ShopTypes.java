package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;

/**
 * The names of the types the fixtures of the package {@code shop} declare, or have generated, that several test files
 * use, and those of the set of the package {@code app} that holds its machine. Each name is written out, a generated
 * one too: the tests pin what the processor calls its types.
 */
final class ShopTypes {

    static final TypeName ORDER = new TypeName("shop.Order");
    static final TypeName ORDER_STATUS = new TypeName("shop.OrderStatus");
    static final TypeName ORDER_TRANSITION = new TypeName("shop.OrderTransition");
    static final TypeName ORDERS = new TypeName("shop.Orders");
    static final TypeName ORDERS_RUNTIME = new TypeName("shop.OrdersRuntime");
    static final TypeName PAYMENTS = new TypeName("shop.Payments");
    static final TypeName SCENARIO = new TypeName("shop.Scenario");

    static final TypeName APP_SHOP = new TypeName("app.Shop");
    static final TypeName APP_SHOP_RUNTIME = new TypeName("app.ShopRuntime");

    private ShopTypes() { }
}
