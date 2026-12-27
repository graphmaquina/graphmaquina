package io.github.graphmaquina.gradle;

/**
 * The names of the graphs of {@link PluginFixture} that several tests share: types, most of them of the order graph
 * of {@link PluginFixture#domainSources()}, and the classes its jar packages. The two have types of their own, so a
 * test that gives one for the other does not compile.
 */
final class OrderNames {

    static final TypeName ORDERS = new TypeName("fx.Orders");
    static final TypeName ACTIONS = new TypeName("fx.Actions");
    static final TypeName UNRELATED = new TypeName("fx.Unrelated");

    /** The machine of {@link PluginFixture#recoverySources()}. */
    static final TypeName TICKETS = new TypeName("fxr.Tickets");

    static final ArchiveEntry ORDERS_GRAPH = new ArchiveEntry("fx/OrdersGraph.class");
    static final ArchiveEntry ORDERS_RUNTIME = new ArchiveEntry("fx/OrdersRuntime.class");
    static final ArchiveEntry STATUS_CLASS = new ArchiveEntry("fx/OrderRefs$Status.class");
    static final ArchiveEntry APPROVE_CLASS = new ArchiveEntry("fx/ActionsRefs$Approve.class");
    static final ArchiveEntry ACCENTED_CLASS = new ArchiveEntry("fx/ActionsRefs$ApproveRésumé.class");
    static final ArchiveEntry UNRELATED_CLASS = new ArchiveEntry("fx/Unrelated.class");

    private OrderNames() { }
}
