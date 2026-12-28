package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;
import java.util.Map;

/** The sources of a machine of the unnamed package, which declare no package at all, that several test files use. */
final class UnnamedFixtures {

    static final String ORDER_STATUS = "public enum OrderStatus { NEW, PAID }\n";

    static final String ORDER_TRANSITION = "public enum OrderTransition { PAY }\n";

    /** The facade over the orders, whose one operation pays an order. */
    static final String ORDERS = """
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            import io.github.graphmaquina.api.Outcome;
            @GenerateGraphApi(reasons = fx.Refusal.class)
            @OrdersGraph.Definition(initial = OrderStatus.NEW, terminals = OrderStatus.PAID,
                state = OrderRefs.Status.class, id = OrderRefs.Id.class)
            @OrdersGraph.StatePolicy(state = OrderStatus.NEW, otherwise = fx.Refusal.ORDER_PAID)
            public interface Orders extends Machine<Order, OrderStatus, OrderTransition> {
                @OrdersGraph.Transition(id = OrderTransition.PAY, from = OrderStatus.NEW, to = OrderStatus.PAID)
                Outcome<Order, OrderStatus, OrderTransition> pay(Order order);
            }
            """;

    private UnnamedFixtures() { }

    /** Adds the enums and the entity {@code Order}, with a marked getter for its identity, to {@code sources}. */
    static void putDomain(Map<TypeName, String> sources) {
        sources.put(UnnamedTypes.ORDER_STATUS, ORDER_STATUS);
        sources.put(UnnamedTypes.ORDER_TRANSITION, ORDER_TRANSITION);
        sources.put(UnnamedTypes.ORDER, """
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class Order {
                    @GraphProperty private OrderStatus status = OrderStatus.NEW;
                    @GraphProperty public String id() { return "o1"; }
                    public OrderStatus status() { return status; }
                    public void status(OrderStatus value) { status = value; }
                }
                """);
    }
}
