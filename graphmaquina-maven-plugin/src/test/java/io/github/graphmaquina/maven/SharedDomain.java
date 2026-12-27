package io.github.graphmaquina.maven;

import io.github.graphmaquina.name.ActionName;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * The names of the two domains the fixtures share, {@link MavenFixture#domainSources} and
 * {@link MavenFixture#writeTestDomain}, and of what a build makes of them.
 */
final class SharedDomain {

    /** The machine of the shared domain. */
    static final ClassName ORDERS = new ClassName("fx.Orders");

    /** The entity of {@link #ORDERS}. */
    static final ClassName ORDER = new ClassName("fx.Order");

    /** The action host of the shared domain. */
    static final ClassName ACTIONS = new ClassName("fx.Actions");

    /** The type of the shared domain that no marker mentions. */
    static final ClassName UNRELATED = new ClassName("fx.Unrelated");

    /** The one action of {@link #ACTIONS}. */
    static final ActionName APPROVE_ACTION = new ActionName("approve");

    /** The symbol generated for {@link #APPROVE_ACTION}. */
    static final ClassName APPROVE = new ClassName("fx.ActionsRefs.Approve");

    /** The machine of the domain of the test source set. */
    static final ClassName TICKETS = new ClassName("fxt.Tickets");

    /** What the index of the shared domain exports, in its order. */
    static final List<ClassName> EXPORTS =
            List.of(ORDERS, APPROVE, new ClassName("fx.OrderRefs.Id"), new ClassName("fx.OrderRefs.Status"));

    /** The class file of the vocabulary generated for {@link #ORDERS}. */
    static final ResourceName ORDERS_GRAPH_CLASS = new ResourceName("fx/OrdersGraph.class");

    /** The class file of the companion generated for {@link #ORDERS}. */
    static final ResourceName ORDERS_RUNTIME_CLASS = new ResourceName("fx/OrdersRuntime.class");

    /** The class file of {@link #APPROVE}. */
    static final ResourceName APPROVE_CLASS = new ResourceName("fx/ActionsRefs$Approve.class");

    /** The class file of {@link #UNRELATED}. */
    static final ResourceName UNRELATED_CLASS = new ResourceName("fx/Unrelated.class");

    /** Where javac writes {@link #ORDERS_GRAPH_CLASS}, relative to the project directory. */
    static final Path COMPILED_ORDERS_GRAPH = Path.of("target/classes/fx/OrdersGraph.class");

    private SharedDomain() {
    }

    /** The names {@code names} spells, as an index exports them. */
    static List<ClassName> classes(String... names) {
        return Stream.of(names).map(ClassName::new).toList();
    }
}
