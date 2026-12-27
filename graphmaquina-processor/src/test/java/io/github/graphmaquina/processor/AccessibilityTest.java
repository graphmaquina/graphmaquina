package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Generated code lives in a package of its own choosing: a machine's companion next to its facade, a set's next
 * to the set. A type it names must be accessible from there, and a declaration that would make it name one that
 * is not is refused with an SG code where it is declared, never left to fail inside a generated file.
 */
class AccessibilityTest {

    private static final TypeName CHARGES = new TypeName("billing.Charges");

    /** A package-private host in another package: its member is public, the class is not. */
    @Test
    void sg505AHostTheCompanionsPackageCannotAccess() {
        Map<TypeName, String> sources = shop("billing.ChargesRefs.Charge.class");
        sources.put(CHARGES, """
                package billing;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                import shop.Order;
                import shop.OrderStatus;
                import shop.OrderTransition;
                final class Charges {
                    @GraphAction public ActionOutcome charge(TransitionContext<Order, OrderStatus, OrderTransition> \
                context) {
                        return ActionOutcome.ok();
                    }
                }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(1, result.countError(DiagnosticCode.SG505), result.describe());
        assertTrue(result.errors().get(0).contains("billing.Charges") && result.errors().get(0).contains("shop"),
                result.describe());
        assertFalse(result.hasGenerated(ShopTypes.ORDERS_RUNTIME), result.describe());
    }

    /** A public host nested in a package-private class of another package is just as unreachable. */
    @Test
    void sg505AHostWhoseEnclosingClassTheCompanionsPackageCannotAccess() {
        Map<TypeName, String> sources = shop("billing.OuterInnerRefs.Charge.class");
        sources.put(new TypeName("billing.Outer"), """
                package billing;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                import shop.Order;
                import shop.OrderStatus;
                import shop.OrderTransition;
                final class Outer {
                    public static final class Inner {
                        @GraphAction public ActionOutcome charge(\
                TransitionContext<Order, OrderStatus, OrderTransition> context) {
                            return ActionOutcome.ok();
                        }
                    }
                }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(1, result.countError(DiagnosticCode.SG505), result.describe());
        assertTrue(result.errors().get(0).contains("billing.Outer"), result.describe());
        assertFalse(result.hasGenerated(ShopTypes.ORDERS_RUNTIME), result.describe());
    }

    /**
     * A set in another package than its machine names the machine's entity, its enums and the hosts it is built
     * with; the facade is public, but the entity and the host are not.
     */
    @Test
    void sg510ASetWhosePackageCannotAccessWhatItsMachinesAreBuiltWith() {
        Map<TypeName, String> sources = shop("PaymentsRefs.Charge.class");
        sources.put(ShopTypes.ORDER, sources.get(ShopTypes.ORDER)
                .replace("public final class Order", "final class Order"));
        sources.put(ShopTypes.PAYMENTS,
                sources.get(ShopTypes.PAYMENTS).replace("public final class Payments", "final class Payments"));
        sources.put(new TypeName("app.Shop"), """
                package app;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                import shop.Orders;
                @StateGraphs
                public interface Shop extends Machines {
                    Orders orders();
                }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(1, result.countError(DiagnosticCode.SG510), result.describe());
        assertTrue(result.errors().get(0).contains("shop.Order") && result.errors().get(0).contains("shop.Payments"),
                result.describe());
        assertFalse(result.hasGenerated(new TypeName("app.ShopRuntime")), result.describe());
        assertTrue(result.hasGenerated(ShopTypes.ORDERS_RUNTIME), result.describe());
    }

    /**
     * A watch types its peer with the peer's entity and enums, which the watching companion names; here the
     * watcher's facade lives in another package than the package-private peer entity.
     */
    @Test
    void sg509AWatchedPeerWhoseEntityTheWatchersPackageCannotAccess() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putPagesPackage(sources);
        sources.put(new TypeName("docs.Docs"), """
                package docs;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.annotation.GraphPeers;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import pages.Doc;
                import pages.DocStatus;
                import pages.DocTransition;
                import pages.DocRefs;
                import pages.PageRefs;
                import pages.PageStatus;
                @GenerateGraphApi
                @GraphPeers(pages.Pages.class)
                @DocsGraph.Definition(initial = DocStatus.DRAFT, terminals = DocStatus.PUBLISHED,
                    state = DocRefs.Status.class, id = DocRefs.Id.class)
                @DocsGraph.StatePolicy(state = DocStatus.DRAFT, otherwise = "a draft is sent to review")
                @DocsGraph.StatePolicy(state = DocStatus.REVIEW, otherwise = "the pages decide")
                @DocsPages.Watch(state = DocStatus.REVIEW, peers = DocRefs.Pages.class, owner = PageRefs.Doc.class,
                    rules = @DocsPages.When(allIn = PageStatus.DONE, transition = DocTransition.PUBLISH))
                public interface Docs extends Machine<Doc, DocStatus, DocTransition> {
                    @DocsGraph.Transition(id = DocTransition.SUBMIT, from = DocStatus.DRAFT, to = DocStatus.REVIEW)
                    Outcome<Doc, DocStatus, DocTransition> submit(Doc doc);
                    @DocsGraph.Transition(id = DocTransition.PUBLISH, from = DocStatus.REVIEW, to = DocStatus.PUBLISHED)
                    Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
                }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(1, result.countError(DiagnosticCode.SG509), result.describe());
        assertTrue(result.errors().get(0).contains("pages.Page"), result.describe());
        assertFalse(result.hasGenerated(new TypeName("docs.DocsRuntime")), result.describe());
    }

    /**
     * A machine the set's package cannot build is refused for that alone, naming the one class to make public: the
     * peer it watches is not asked of a set that will not hold it.
     */
    @Test
    void sg510AMachineTheSetCannotBuildIsNotAskedForItsPeers() {
        Map<TypeName, String> sources = TypedFixtures.watching();
        sources.put(FxTypes.DOC_ACTIONS, sources.get(FxTypes.DOC_ACTIONS)
                .replace("public final class DocActions", "final class DocActions"));
        sources.put(new TypeName("app.Shelf"), """
                package app;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                import fx.Docs;
                @StateGraphs
                public interface Shelf extends Machines {
                    Docs docs();
                }
                """);
        sources.remove(FxTypes.LIBRARY);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG510 + "] docs holds fx.Docs, which the companion of Shelf builds"
                + " with fx.DocActions, which package app, where that companion is generated, cannot access: make it"
                + " public, or declare the set in the package of Docs"), result.errors(), result.describe());
    }

    /**
     * An action whose host the companion cannot name is refused for that alone, naming the one class to make public:
     * the timeout of its edge is not judged against an action that was not bound.
     */
    @Test
    void sg505AnInaccessibleHostIsTheOnlyProblemOfAnEdgeWithATimeout() {
        Map<TypeName, String> sources = shop("billing.ChargesRefs.Charge.class,\n"
                + "        timeout = @io.github.graphmaquina.annotation.Timeout(seconds = 5)");
        sources.put(CHARGES, """
                package billing;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                import shop.Order;
                import shop.OrderStatus;
                import shop.OrderTransition;
                final class Charges {
                    @GraphAction public ActionOutcome charge(TransitionContext<Order, OrderStatus, OrderTransition> \
                context) {
                        return ActionOutcome.ok();
                    }
                }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG505 + "] billing.ChargesRefs.Charge makes the companion of Orders"
                + " name billing.Charges, which package shop, where that companion is generated, cannot access: make it"
                + " public"), result.errors(), result.describe());
    }

    /** The package {@code pages}: a document with its states, and a package-private page with its machine. */
    private static void putPagesPackage(Map<TypeName, String> sources) {
        sources.put(new TypeName("pages.DocStatus"),
                "package pages;\npublic enum DocStatus { DRAFT, REVIEW, PUBLISHED }\n");
        sources.put(new TypeName("pages.DocTransition"),
                "package pages;\npublic enum DocTransition { SUBMIT, PUBLISH }\n");
        sources.put(new TypeName("pages.PageStatus"), "package pages;\npublic enum PageStatus { OPEN, DONE }\n");
        sources.put(new TypeName("pages.PageTransition"), "package pages;\npublic enum PageTransition { FINISH }\n");
        sources.put(new TypeName("pages.Doc"), """
                package pages;
                import io.github.graphmaquina.annotation.GraphProperty;
                import java.util.ArrayList;
                import java.util.Collection;
                import java.util.List;
                public final class Doc {
                    @GraphProperty private DocStatus status = DocStatus.DRAFT;
                    private final List<Page> pages = new ArrayList<>();
                    @GraphProperty public String id() { return "doc"; }
                    public DocStatus status() { return status; }
                    public void status(DocStatus value) { status = value; }
                    @GraphProperty public Collection<Page> pages() { return pages; }
                }
                """);
        sources.put(new TypeName("pages.Page"), """
                package pages;
                import io.github.graphmaquina.annotation.GraphProperty;
                import java.util.Optional;
                final class Page {
                    @GraphProperty private PageStatus status = PageStatus.OPEN;
                    @GraphProperty public String id() { return "page"; }
                    public PageStatus status() { return status; }
                    public void status(PageStatus value) { status = value; }
                    @GraphProperty public Optional<Doc> doc() { return Optional.empty(); }
                }
                """);
        sources.put(new TypeName("pages.Pages"), """
                package pages;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                @GenerateGraphApi
                @PagesGraph.Definition(initial = PageStatus.OPEN, terminals = PageStatus.DONE,
                    state = PageRefs.Status.class, id = PageRefs.Id.class)
                @PagesGraph.StatePolicy(state = PageStatus.OPEN, otherwise = "a page is finished")
                public interface Pages extends Machine<Page, PageStatus, PageTransition> {
                    @PagesGraph.Transition(id = PageTransition.FINISH, from = PageStatus.OPEN, to = PageStatus.DONE)
                    Outcome<Page, PageStatus, PageTransition> finish(Page page);
                }
                """);
    }

    /** The shop domain, every type public, with the facade's payment bound to {@code action}. */
    private static Map<TypeName, String> shop(String action) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(ShopTypes.ORDER_STATUS, "package shop;\npublic enum OrderStatus { NEW, PAID, CANCELLED }\n");
        sources.put(ShopTypes.ORDER_TRANSITION, "package shop;\npublic enum OrderTransition { PAY, CANCEL }\n");
        sources.put(ShopTypes.ORDER, """
                package shop;
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class Order {
                    @GraphProperty private OrderStatus status = OrderStatus.NEW;
                    @GraphProperty public String id() { return "o1"; }
                    public OrderStatus status() { return status; }
                    public void status(OrderStatus value) { status = value; }
                }
                """);
        sources.put(ShopTypes.PAYMENTS, """
                package shop;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                public final class Payments {
                    @GraphAction public ActionOutcome charge(TransitionContext<Order, OrderStatus, OrderTransition> \
                context) {
                        return ActionOutcome.ok();
                    }
                }
                """);
        sources.put(ShopTypes.ORDERS, """
                package shop;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import static shop.OrderStatus.*;
                import static shop.OrderTransition.*;
                @GenerateGraphApi
                @OrdersGraph.Definition(initial = NEW, terminals = {PAID, CANCELLED}, state = OrderRefs.Status.class,
                    id = OrderRefs.Id.class)
                @OrdersGraph.StatePolicy(state = NEW, otherwise = "a new order is paid or cancelled")
                public interface Orders extends Machine<Order, OrderStatus, OrderTransition> {
                    @OrdersGraph.Transition(id = PAY, from = NEW, to = PAID, action = %s)
                    Outcome<Order, OrderStatus, OrderTransition> pay(Order order);

                    @OrdersGraph.Transition(id = CANCEL, from = NEW, to = CANCELLED)
                    Outcome<Order, OrderStatus, OrderTransition> cancel(Order order);
                }
                """.formatted(action));
        return sources;
    }
}
