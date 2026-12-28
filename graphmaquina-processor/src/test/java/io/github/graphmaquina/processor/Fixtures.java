package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.name.StateName;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Source fixtures shared by the processor tests. Everything lives in package {@code fx}, but for the domain of
 * {@link #shop}, which lives in {@code shop}, and every generated type a fixture names is one the pre-javac generator
 * produces from these very sources, so a fixture is prepared and compiled exactly as a consumer build does.
 */
final class Fixtures {

    static final String DOC_STATUS = """
            package fx;
            public enum DocStatus { DRAFT, REVIEW, PUBLISHED, ARCHIVED }
            """;

    static final String DOC_TRANSITION = """
            package fx;
            public enum DocTransition { SUBMIT, PUBLISH, AUTO_PUBLISH, RETURN, ARCHIVE }
            """;

    /** The states of a document that is only published, for a domain of its own. */
    static final String TWO_DOC_STATES = "package fx;\npublic enum DocStatus { DRAFT, PUBLISHED }\n";

    /** The one transition between {@link #TWO_DOC_STATES}. */
    static final String ONE_DOC_TRANSITION = "package fx;\npublic enum DocTransition { PUBLISH }\n";

    /** The transitions of a document that is published in two ways. */
    static final String TWO_DOC_TRANSITIONS = "package fx;\npublic enum DocTransition { PUBLISH, AUTO_PUBLISH }\n";

    /** The transitions of a document that is published at once or after a review. */
    static final String SUBMIT_OR_PUBLISH = "package fx;\npublic enum DocTransition { SUBMIT, PUBLISH }\n";

    /** The transitions of a document whose review may send it back. */
    static final String REVIEW_TRANSITIONS =
            "package fx;\npublic enum DocTransition { SUBMIT, PUBLISH, RETURN }\n";

    /** The transitions of a document whose publication may fail. */
    static final String FAILING_TRANSITIONS =
            "package fx;\npublic enum DocTransition { PUBLISH, FAIL, ARCHIVE }\n";

    /** The one transition of the notes. */
    static final String NOTE_TRANSITION = "package fx;\npublic enum NoteTransition { FILE }\n";

    /** A class of the package of the documents that hides the package {@code external} there. */
    static final String HIDING_EXTERNAL = "package fx;\npublic final class external { }\n";

    /** A host that a test extends, whose one hook may be overridden. */
    static final String BASE_HOOKS = """
            package fx;
            import io.github.graphmaquina.annotation.GraphHook;
            public class BaseHooks {
                @GraphHook public void notified(Doc doc) { }
            }
            """;

    /** The start of the writer of the state of {@link #DOC}. */
    static final String STATUS_WRITER = "public void setStatus(";

    /** How the condition of {@link TypedFixtures#watching()} takes the pages of a document. */
    static final String WATCHED_PAGES = "Iterable<? extends Page> pages";

    /** The package of the documents. */
    static final PackageName FX = FxTypes.DOC.topLevelPackage();

    /** The first line of a source of the package {@code name}. */
    static String declaring(PackageName name) {
        return "package " + name + ";\n";
    }

    /** The first line of a source of the package {@code fx}. */
    static final String PACKAGE = "package fx;\n";

    /** The states of a document that is reviewed and published. */
    static final String THREE_DOC_STATES = "package fx;\npublic enum DocStatus { DRAFT, REVIEW, PUBLISHED }\n";

    /** The states of a document that is reviewed, published and then retired. */
    static final String DOC_STATES_WITH_RETIRED = """
            package fx;
            public enum DocStatus { DRAFT, REVIEW, PUBLISHED, RETIRED }
            """;

    /** The transitions between {@link #DOC_STATES_WITH_RETIRED}. */
    static final String DOC_TRANSITIONS_WITH_RETIRE = """
            package fx;
            public enum DocTransition { SUBMIT, PUBLISH, RETURN, PEEK, RETIRE }
            """;

    /** A class with an annotation that is not of the library. */
    static final String MARKED = "package fx;\n@SuppressWarnings(\"unused\")\npublic final class Marked { }\n";

    /** A document without members, for the tests that need its name alone. */
    static final String BARE_DOC = "package fx;\npublic final class Doc { }\n";

    static final String PAGE_STATUS = """
            package fx;
            public enum PageStatus { OPEN, DONE }
            """;

    static final String PAGE_TRANSITION = """
            package fx;
            public enum PageTransition { FINISH }
            """;

    static final String DOC = """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            import java.util.ArrayList;
            import java.util.List;
            public final class Doc {
                private final String id;
                @GraphProperty private DocStatus status = DocStatus.DRAFT;
                @GraphProperty private final List<Page> pages = new ArrayList<>();
                public Doc(String id) { this.id = id; }
                @GraphProperty public String getId() { return id; }
                public DocStatus getStatus() { return status; }
                public void setStatus(DocStatus status) { this.status = status; }
                public List<Page> getPages() { return pages; }
                void attach(Page page) { pages.add(page); }
            }
            """;

    static final String PAGE = """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            import java.util.Optional;
            public final class Page {
                private final String id;
                @GraphProperty private PageStatus status = PageStatus.OPEN;
                private final Doc doc;
                public Page(String id, Doc doc) { this.id = id; this.doc = doc; if (doc != null) { doc.attach(this); } }
                @GraphProperty public String id() { return id; }
                public PageStatus status() { return status; }
                public void status(PageStatus status) { this.status = status; }
                @GraphProperty public Optional<Doc> doc() { return Optional.ofNullable(doc); }
            }
            """;

    static final String DOC_ACTIONS = """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            import io.github.graphmaquina.annotation.GraphCondition;
            import io.github.graphmaquina.annotation.GraphGuard;
            import io.github.graphmaquina.annotation.GraphHook;
            import io.github.graphmaquina.api.ActionOutcome;
            import io.github.graphmaquina.api.GuardContext;
            import io.github.graphmaquina.api.GuardResult;
            import io.github.graphmaquina.api.PeerView;
            import io.github.graphmaquina.api.TransitionContext;
            import java.util.ArrayList;
            import java.util.Collection;
            import java.util.List;
            import java.util.concurrent.CompletableFuture;
            import java.util.concurrent.CompletionStage;
            public class DocActions {
                public final List<String> calls = new ArrayList<>();
                public boolean approved = true;
                @GraphAction public ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> ctx) { \
            calls.add("publish"); return ActionOutcome.ok(); }
                @GraphAction public ActionOutcome autoPublish(TransitionContext<Doc, DocStatus, DocTransition> ctx) { \
            calls.add("autoPublish"); return ActionOutcome.ok(); }
                @GraphAction public CompletionStage<ActionOutcome> \
            archiveAsync(TransitionContext<Doc, DocStatus, DocTransition> ctx) {
                    calls.add("archive");
                    return CompletableFuture.completedFuture(ActionOutcome.ok());
                }
                @GraphGuard public GuardResult approved(GuardContext<Doc, DocStatus, DocTransition> ctx) {
                    return approved ? GuardResult.pass() : GuardResult.reject(Refusal.NOT_APPROVED);
                }
                @GraphGuard public static GuardResult ready(GuardContext<Doc, DocStatus, DocTransition> ctx) { \
            return GuardResult.pass(); }
                @GraphHook public void notify(Doc doc) { calls.add("notify:" + doc.getId()); }
                @GraphCondition public boolean allPagesDone(Doc doc, Collection<? extends Page> pages, \
            PeerView<Page, PageStatus, PageTransition> view) {
                    return view.allIn(pages, PageStatus.DONE);
                }
            }
            """;

    static final String PAGES = """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            import io.github.graphmaquina.api.Outcome;
            import static fx.PageStatus.DONE;
            import static fx.PageStatus.OPEN;
            import static fx.PageTransition.FINISH;
            @GenerateGraphApi(reasons = Refusal.class)
            @PagesGraph.Definition(initial = OPEN, terminals = DONE, state = PageRefs.Status.class, \
            id = PageRefs.Id.class)
            @PagesGraph.StatePolicy(state = OPEN, otherwise = Refusal.PAGE_FINISHED)
            public interface Pages extends Machine<Page, PageStatus, PageTransition> {
                @PagesGraph.Transition(id = FINISH, from = OPEN, to = DONE)
                Outcome<Page, PageStatus, PageTransition> finish(Page page);
            }
            """;

    /** Ten lines, so the first line of a header is line 11 of the facade it opens. */
    static final String DOCS_IMPORTS = """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.annotation.GraphPeers;
            import io.github.graphmaquina.annotation.Timeout;
            import io.github.graphmaquina.api.Machine;
            import io.github.graphmaquina.api.Outcome;
            import java.io.IOException;
            import static fx.DocStatus.*;
            import static fx.DocTransition.*;
            @GenerateGraphApi(reasons = Refusal.class)
            """;

    /** The line the diagnostics of a header are anchored at, counted from the first line of the facade. */
    static final int HEADER_LINE = 11;

    static final FacadeHeader DOCS_HEADER = new FacadeHeader("""
            @DocsGraph.Definition(initial = DRAFT, terminals = ARCHIVED, allowsCycle = REVIEW, \
            state = DocRefs.Status.class, id = DocRefs.Id.class)
            @DocsGraph.StatePolicy(state = DRAFT, otherwise = Refusal.DRAFT_SENT_TO_REVIEW)
            @DocsGraph.StatePolicy(state = REVIEW, otherwise = Refusal.REVIEW_PUBLISHED_OR_SENT_BACK)
            @DocsGraph.StatePolicy(state = PUBLISHED, otherwise = Refusal.PUBLISHED_ONLY_ARCHIVED)
            @DocsGraph.Transition(id = RETURN, from = REVIEW, to = DRAFT)
            """);

    static final FacadeMembers DOCS_BODY = new FacadeMembers("""
                @DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)
                Outcome<Doc, DocStatus, DocTransition> submit(Doc doc);
                @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED, \
            action = DocActionsRefs.Publish.class,
                        guards = DocActionsRefs.Approved.class, onFailure = RETURN, \
            afterCommit = DocActionsRefs.Notify.class)
                Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
                @DocsGraph.Transition(id = ARCHIVE, from = PUBLISHED, to = ARCHIVED, \
            action = DocActionsRefs.ArchiveAsync.class, timeout = @Timeout(seconds = 2))
                Outcome<Doc, DocStatus, DocTransition> archive(Doc doc);
            """);

    /** A second operation reaching PUBLISHED from REVIEW through its own identifier, never through PUBLISH's. */
    static final String AUTO_PUBLISH = """
                @DocsGraph.Transition(id = AUTO_PUBLISH, from = REVIEW, to = PUBLISHED, \
            action = DocActionsRefs.AutoPublish.class)
                Outcome<Doc, DocStatus, DocTransition> autoPublish(Doc doc);
            """;

    /** {@link #DOCS_HEADER} whose policy of the drafts names them twice, the one mistake of its machine. */
    static final FacadeHeader DOCS_HEADER_WITH_A_STATE_TWICE =
            DOCS_HEADER.replace("state = DRAFT, otherwise", "state = {DRAFT, DRAFT}, otherwise");

    /** {@link #PAGES} whose one policy names its state twice, the one mistake of its machine. */
    static final String PAGES_WITH_A_STATE_TWICE =
            PAGES.replace("state = OPEN, otherwise", "state = {OPEN, OPEN}, otherwise");

    /** The declaration of the class {@code DocActions}, which a test edits in the source of an action host. */
    static final String HOST_DECLARATION = "public final class DocActions {";

    /** An exception an action may name in {@code failsOn}. */
    static final String BROKEN = """
            package fx;
            public final class Broken extends RuntimeException {
                private static final long serialVersionUID = 1L;
            }
            """;

    /** A kind of failure a recovery may name. */
    static final String UNAVAILABLE = """
            package fx;
            import io.github.graphmaquina.api.FailureKind;
            public record Unavailable() implements FailureKind { }
            """;

    /**
     * What an edge declares in the place of {@link FacadeTexts#RETURN_ROUTE} to fail on {@link #BROKEN} and to recover
     * from {@link #UNAVAILABLE} too.
     */
    static final String FAILURE_ROUTES = """
            failsOn = Broken.class,
            recoveries = @DocsGraph.Recovery(kind = Unavailable.class, transition = RETURN),
            onFailure = RETURN,""";

    /** What {@link #DOCS_BODY} spells to run the archive asynchronously, so a test can make it synchronous. */
    static final String ASYNC_ARCHIVE = "action = DocActionsRefs.ArchiveAsync.class, timeout = @Timeout(seconds = 2)";

    /** What {@link #DOCS_BODY} spells to publish, so a test can bind the operation to another host. */
    static final String PUBLISH_BINDING = FacadeTexts.PUBLISH_ACTION + ",\n"
            + "            " + FacadeTexts.APPROVED_GUARD + ", onFailure = RETURN,"
            + " afterCommit = DocActionsRefs.Notify.class";

    /** The pair Docs watches and the watch that uses it; both halves of a pair are declared together. */
    static final String DOCS_WATCH = """
            @GraphPeers(Pages.class)
            @DocsPages.Watch(state = REVIEW, peers = DocRefs.Pages.class, owner = PageRefs.Doc.class,
                    rules = @DocsPages.When(allIn = PageStatus.DONE, transition = PUBLISH))
            """;

    static final String LIBRARY = """
            package fx;
            import io.github.graphmaquina.annotation.StateGraphs;
            import io.github.graphmaquina.api.Machines;
            @StateGraphs
            public interface Library extends Machines {
                Docs docs();
                Pages pages();
            }
            """;

    /** The set that holds {@code Docs} alone. */
    static final String DOCS_LIBRARY = """
            package fx;
            import io.github.graphmaquina.annotation.StateGraphs;
            import io.github.graphmaquina.api.Machines;
            @StateGraphs public interface Library extends Machines { Docs docs(); }
            """;

    /** A set whose one accessor returns no machine. */
    static final String SHELF = """
            package fx;
            import io.github.graphmaquina.annotation.StateGraphs;
            import io.github.graphmaquina.api.Machines;
            @StateGraphs
            public interface Shelf extends Machines {
                String label();
            }
            """;

    /** A written class that has the name of the companion of {@code fx.Pages}. */
    static final String WRITTEN_PAGES_RUNTIME = "package fx;\npublic final class PagesRuntime { }\n";

    /** The entity of the shop domain. */
    static final String SHOP_ORDER = """
            package shop;
            import io.github.graphmaquina.annotation.GraphProperty;
            public final class Order {
                @GraphProperty private OrderStatus status = OrderStatus.NEW;
                @GraphProperty public String id() { return "o1"; }
                public OrderStatus status() { return status; }
                public void status(OrderStatus value) { status = value; }
            }
            """;

    /** The action {@link #shop()} pays an order with, as its edge names it. */
    static final SpelledName SHOP_CHARGE = new SpelledName("PaymentsRefs.Charge");

    /** The states of an order that is only paid. */
    static final String TWO_ORDER_STATES = "package shop;\npublic enum OrderStatus { NEW, PAID }\n";

    /** The one transition between {@link #TWO_ORDER_STATES}. */
    static final String ONE_ORDER_TRANSITION = "package shop;\npublic enum OrderTransition { PAY }\n";

    /** The set of the package {@code app} that holds the machine of {@link #shop()}. */
    static final String APP_SHOP = """
            package app;
            import io.github.graphmaquina.annotation.StateGraphs;
            import io.github.graphmaquina.api.Machines;
            import shop.Orders;
            @StateGraphs
            public interface Shop extends Machines {
                Orders orders();
            }
            """;

    /** A generic class whose inner class is a document. */
    static final String STORE = """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            public final class Store<T> {
                public final class Doc {
                    @GraphProperty private DocStatus status = DocStatus.DRAFT;
                    @GraphProperty public String id() { return "doc"; }
                    public DocStatus status() { return status; }
                    public void status(DocStatus value) { status = value; }
                }
            }
            """;

    /** The instant the clocks of the tests stand at. */
    static final Instant NOON = Instant.parse("2026-10-10T12:00:00Z");

    /** The reader of the state of {@link #DOC}. */
    static final MemberName GET_STATUS = new MemberName("getStatus");

    /** The reader of the state of {@link #PAGE}, and of the entities of the other fixtures. */
    static final MemberName STATUS = new MemberName("status");

    /** The field of {@link #DOC_ACTIONS} that lists what ran. */
    static final MemberName CALLS = new MemberName("calls");

    /** What another processor generates as {@link FxTypes#NOTICE}. */
    static final String NOTICE = "package fx;\npublic final class Notice { }\n";

    /** What a host that extends it inherits: an overload closer to what the companion passes to the condition. */
    static final String OVERLOADS = """
            package fx.gen;
            import fx.*;
            public class Overloads {
                public String selected = "none";
                public boolean ready(Doc doc, java.util.Collection<? extends Page> pages,
                        io.github.graphmaquina.api.PeerView<Page, PageStatus, PageTransition> view) {
                    selected = "the overload";
                    return true;
                }
            }
            """;

    /** A run that submits a document with one open page and reads which method its host says the watch called. */
    static final String WATCH_SCENARIO = """
            package fx;
            public final class Scenario {
                public static String run() {
                    DocActions actions = new DocActions();
                    Library library = LibraryRuntime.builder(actions).build();
                    Doc doc = new Doc("doc");
                    new Page("page", doc);
                    library.docs().submit(doc);
                    library.docs().reevaluate(doc);
                    return actions.selected;
                }
            }
            """;

    /** A kind of failure that no edge of the shared facades names. */
    static final String BUSY = """
            package fx;
            public record Busy() implements io.github.graphmaquina.api.FailureKind { }
            """;

    /** {@link #DOCS_WATCH} whose rule executes {@code ARCHIVE}, which its state declares no edge for. */
    static final String WATCH_OF_AN_UNDECLARED_EDGE =
            DOCS_WATCH.replace(FacadeTexts.EXECUTES_PUBLISH, "transition = ARCHIVE");

    /** The input that several tests give an operation, a type of another package. */
    static final String VERDICT = """
            package external;
            public record Verdict(boolean accepted) { }
            """;

    /** The class whose nested type {@code Nested} is an input too. */
    static final String TYPES = """
            package external;
            public final class Types { public record Nested(int n) { } }
            """;

    private Fixtures() { }

    /** A new document of the classes {@code result} compiled, all with the same identity. */
    static Object newDoc(Compilation.Result result) throws ReflectiveOperationException {
        return result.load(FxTypes.DOC).getConstructor(String.class).newInstance("d1");
    }

    /** A new page of {@code doc}, or of none where it is null, all with the same identity. */
    static Object newPage(Compilation.Result result, Object doc) throws ReflectiveOperationException {
        return result.load(FxTypes.PAGE).getConstructor(String.class, result.load(FxTypes.DOC)).newInstance("p1", doc);
    }

    /** The state that {@code reader}, a method of {@code entity}, answers. */
    static StateName state(Object entity, MemberName reader) throws ReflectiveOperationException {
        return StateName.of((Enum<?>) entity.getClass().getMethod(reader.value()).invoke(entity));
    }

    /** {@code docsSource}, a source of the facade {@code Docs}, whose interface is named {@code name}. */
    static String docsNamed(SimpleName name, String docsSource) {
        return renamed(FxTypes.DOCS, name, docsSource);
    }

    /** {@code docsSource}, a source of a facade, with {@code importsText} above its first static import. */
    static String importing(String importsText, String docsSource) {
        String first = "import static";
        return docsSource.replaceFirst(first, importsText + first);
    }

    /** {@code hostSource}, a source of {@code DocActions}, whose class goes on with {@code clause}. */
    static String hostDeclaredWith(String clause, String hostSource) {
        String declaration = "class DocActions";
        return hostSource.replace(declaration, declaration + " " + clause);
    }

    /**
     * Has the edge that publishes in the facade {@code Docs} of {@code sources} recover from {@link #UNAVAILABLE} by
     * {@code FAIL}, an edge from the drafts to {@code FAILED} that the facade declares then.
     */
    static void recoverByFailing(Map<TypeName, String> sources) {
        sources.put(FxTypes.UNAVAILABLE, UNAVAILABLE);
        sources.put(FxTypes.DOCS, withPublishElements(sources.get(FxTypes.DOCS), EdgeElements.FAIL_AS_RECOVERY)
                .replace(FacadeTexts.DECLARATION, "@DocsGraph.Transition(id = FAIL, from = DRAFT, to = FAILED)\n"
                        + FacadeTexts.DECLARATION));
    }

    /** {@code librarySource}, a source of the set {@code Library}, whose interface is named {@code name}. */
    static String libraryNamed(SimpleName name, String librarySource) {
        return renamed(FxTypes.LIBRARY, name, librarySource);
    }

    /** {@code source}, which declares the interface {@code type}, with that interface named {@code name}. */
    private static String renamed(TypeName type, SimpleName name, String source) {
        String keyword = "interface ";
        return source.replace(keyword + type.simpleName() + " ", keyword + name + " ");
    }

    /** The fx domain: entities, enums and DocActions. */
    static Map<TypeName, String> domain() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(FxTypes.DOC_STATUS, DOC_STATUS);
        sources.put(FxTypes.DOC_TRANSITION, DOC_TRANSITION);
        sources.put(FxTypes.PAGE_STATUS, PAGE_STATUS);
        sources.put(FxTypes.PAGE_TRANSITION, PAGE_TRANSITION);
        sources.put(FxTypes.DOC, DOC);
        sources.put(FxTypes.PAGE, PAGE);
        sources.put(FxTypes.DOC_ACTIONS, DOC_ACTIONS);
        return sources;
    }

    /** A Docs interface with {@code header} over its declaration and {@code members} inside it. */
    static String docs(FacadeHeader header, FacadeMembers members) {
        return DOCS_IMPORTS + header
                + FacadeTexts.OPENING + members + "}\n";
    }

    /** The domain plus a Docs interface. */
    static Map<TypeName, String> withDocs(FacadeHeader header, FacadeMembers members) {
        Map<TypeName, String> sources = domain();
        sources.put(FxTypes.DOCS, docs(header, members));
        return sources;
    }

    /** The domain, Pages, and a Docs interface. */
    static Map<TypeName, String> withPages(FacadeHeader header, FacadeMembers members) {
        Map<TypeName, String> sources = withDocs(header, members);
        sources.put(FxTypes.PAGES, PAGES);
        return sources;
    }

    /** Domain, Pages, Docs and a set interface. */
    static Map<TypeName, String> withLibrary(FacadeHeader header, FacadeMembers members, String librarySource) {
        Map<TypeName, String> sources = withPages(header, members);
        sources.put(FxTypes.LIBRARY, librarySource);
        return sources;
    }

    /** The valid Docs machine: {@link #DOCS_HEADER} and {@link #DOCS_BODY} over the fx domain. */
    static Map<TypeName, String> validDocs() {
        return withDocs(DOCS_HEADER, DOCS_BODY);
    }

    /**
     * {@code docsSource}, a facade of {@link TypedFixtures}, with {@code elements} after the action {@code publish} of
     * its edge.
     */
    static String withPublishElements(String docsSource, EdgeElements elements) {
        return docsSource.replace(FacadeTexts.PUBLISH_ACTION + ")",
                FacadeTexts.PUBLISH_ACTION + elements.elements() + ")");
    }

    /** The shop domain, whose orders are paid with {@link #SHOP_CHARGE}. */
    static Map<TypeName, String> shop() {
        return shop(SHOP_CHARGE);
    }

    /** The shop domain: orders paid with {@code action}, as the facade spells its symbol, and the facade over them. */
    static Map<TypeName, String> shop(SpelledName action) {
        return shop(action, "");
    }

    /** The same, with {@code elementsText}, which start with a comma, after the action of the edge that pays. */
    static Map<TypeName, String> shop(SpelledName action, String elementsText) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(ShopTypes.ORDER_STATUS, "package shop;\npublic enum OrderStatus { NEW, PAID, CANCELLED }\n");
        sources.put(ShopTypes.ORDER_TRANSITION, "package shop;\npublic enum OrderTransition { PAY, CANCEL }\n");
        sources.put(ShopTypes.ORDER, SHOP_ORDER);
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
                @GenerateGraphApi(reasons = fx.Refusal.class)
                @OrdersGraph.Definition(initial = NEW, terminals = {PAID, CANCELLED}, state = OrderRefs.Status.class,
                    id = OrderRefs.Id.class)
                @OrdersGraph.StatePolicy(state = NEW, otherwise = fx.Refusal.ORDER_PAID_OR_CANCELLED)
                public interface Orders extends Machine<Order, OrderStatus, OrderTransition> {
                    @OrdersGraph.Transition(id = PAY, from = NEW, to = PAID, action = %s.class%s)
                    Outcome<Order, OrderStatus, OrderTransition> pay(Order order);

                    @OrdersGraph.Transition(id = CANCEL, from = NEW, to = CANCELLED)
                    Outcome<Order, OrderStatus, OrderTransition> cancel(Order order);
                }
                """.formatted(action, elementsText));
        return sources;
    }
}
