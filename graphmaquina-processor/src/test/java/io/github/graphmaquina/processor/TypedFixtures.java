package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.name.TransitionName;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Source fixtures, one entry per compilation unit. Everything lives in package {@code fx}, and no entry names a
 * generated type the pre-javac generator does not produce from these very sources, so the fixture can be prepared and
 * compiled exactly as a consumer build does.
 */
final class TypedFixtures {

    /** The one transition of {@link #minimal()}. */
    static final TransitionName PUBLISH = new TransitionName("PUBLISH");
    static final TransitionName ARCHIVE = new TransitionName("ARCHIVE");
    static final TransitionName SUBMIT = new TransitionName("SUBMIT");
    static final TransitionName PEEK = new TransitionName("PEEK");
    static final TransitionName FAIL = new TransitionName("FAIL");

    /** The exit of the sub-machine a document is bound to. */
    static final TransitionName COMPLETE = new TransitionName("COMPLETE");

    /** The header of a machine that takes a draft to review and publishes it: three states, one of them terminal. */
    static final FacadeHeader REVIEW_HEADER = new FacadeHeader("""
            @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED,
                state = DocRefs.Status.class, id = DocRefs.Id.class)
            @DocsGraph.StatePolicy(state = DRAFT, otherwise = Refusal.DRAFT_SENT_TO_REVIEW)
            @DocsGraph.StatePolicy(state = REVIEW, otherwise = Refusal.REVIEW_PUBLISHED)
            """);

    /** The line of the page of {@link #watching()} that reads its document. */
    static final String OWNER_READER = "@GraphProperty public Optional<Doc> doc() { return Optional.of(doc); }";

    /** The two operations of that machine, which run nothing. */
    static final FacadeMembers REVIEW_OPERATIONS = new FacadeMembers("""
                @DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)
                Outcome<Doc, DocStatus, DocTransition> submit(Doc doc);
                @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED)
                Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
            """);

    /**
     * The header of a machine whose review is published or sent back to the draft, by an edge a test adds: the review
     * allows that cycle.
     */
    static final FacadeHeader RETURNING_HEADER = new FacadeHeader("""
            @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED, allowsCycle = REVIEW,
                state = DocRefs.Status.class, id = DocRefs.Id.class)
            @DocsGraph.StatePolicy(state = DRAFT, otherwise = Refusal.DRAFT_SENT_TO_REVIEW)
            @DocsGraph.StatePolicy(state = REVIEW, otherwise = Refusal.REVIEW_PUBLISHED_OR_SENT_BACK)
            """);

    /** That header with the edge that sends the review back. */
    static final FacadeHeader REVIEW_CYCLE_HEADER = RETURNING_HEADER.with(FacadeTexts.RETURN_EDGE + "\n");

    /** {@link #RETURNING_HEADER} without the cycle, for the machines whose review sends nothing back to the draft. */
    static final FacadeHeader STRAIGHT_HEADER =
            RETURNING_HEADER.replace(" " + FacadeTexts.REVIEW_CYCLE + ",", "");

    /** The host of {@link #minimal()}, whose one member is the action that publishes. */
    static final String PUBLISHING_HOST = """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            import io.github.graphmaquina.api.ActionOutcome;
            import io.github.graphmaquina.api.TransitionContext;
            public final class DocActions {
                @GraphAction public ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> \
            context) {
                    return ActionOutcome.ok();
                }
            }
            """;

    /** The entity of {@link #minimal()} and of {@link #domain()}: a state and one fixed identity. */
    static final String SMALL_DOC = """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            public final class Doc {
                @GraphProperty private DocStatus status = DocStatus.DRAFT;
                @GraphProperty public String id() { return "doc"; }
                public DocStatus status() { return status; }
                public void status(DocStatus value) { status = value; }
            }
            """;

    private TypedFixtures() { }

    /**
     * The smallest complete machine: a state enum, a transition enum, an entity exporting its state and its
     * identity, an action host and the machine that declares the graph with the vocabulary generated for it.
     */
    static Map<TypeName, String> minimal() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putMinimalDomain(sources);
        sources.put(FxTypes.DOC_ACTIONS, PUBLISHING_HOST);
        sources.put(FxTypes.DOCS, """
                package fx;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import static fx.DocStatus.*;
                import static fx.DocTransition.*;
                @GenerateGraphApi(reasons = Refusal.class)
                @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED,
                    state = DocRefs.Status.class, id = DocRefs.Id.class)
                @DocsGraph.StatePolicy(state = DRAFT, otherwise = Refusal.PUBLISH_BEFORE_FINISHING)
                public interface Docs extends Machine<Doc, DocStatus, DocTransition> {
                    @DocsGraph.Transition(id = PUBLISH, from = DRAFT, to = PUBLISHED, \
                action = DocActionsRefs.Publish.class)
                    Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
                }
                """);
        return sources;
    }

    /** {@code sources} with the entity {@code Doc}, and the references generated for it, named {@code name}. */
    static Map<TypeName, String> withDocNamed(SimpleName name, Map<TypeName, String> sources) {
        Map<TypeName, String> renamed = new LinkedHashMap<>();
        sources.forEach((TypeName type, String text) -> renamed.put(
                type.equals(FxTypes.DOC) ? Fixtures.FX.type(name) : type,
                text.replaceAll("\\bDoc\\b", name.value()).replace("DocRefs", name + "Refs")));
        return renamed;
    }

    /**
     * The minimal fixture with {@code parameters} as those of its operation and {@code membersText} after it.
     * Its identifiers gain {@code FAIL} and {@code ARCHIVE}, which no edge declares.
     */
    static Map<TypeName, String> minimal(FacadeTexts.Parameters parameters, String membersText) {
        Map<TypeName, String> sources = minimal();
        sources.put(FxTypes.DOC_TRANSITION, Fixtures.FAILING_TRANSITIONS);
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(FacadeTexts.PUBLISH_LINE,
                "    " + FacadeTexts.OUTCOME + " publish(" + parameters + ");\n" + membersText));
        return sources;
    }

    /** The states, the changes and the entity of {@link #minimal()}. */
    private static void putMinimalDomain(Map<TypeName, String> sources) {
        sources.put(FxTypes.DOC_STATUS, Fixtures.TWO_DOC_STATES);
        sources.put(FxTypes.DOC_TRANSITION, Fixtures.ONE_DOC_TRANSITION);
        sources.put(FxTypes.DOC, SMALL_DOC);
    }

    /**
     * The domain the structural fixtures vary: three states, three identifiers, the same entity, and one host
     * exporting a synchronous action, an asynchronous one, a guard and a hook, so a fixture only has to write
     * its facade.
     */
    static Map<TypeName, String> domain() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(FxTypes.DOC_STATUS, Fixtures.THREE_DOC_STATES);
        sources.put(FxTypes.DOC_TRANSITION, Fixtures.REVIEW_TRANSITIONS);
        sources.put(FxTypes.DOC, SMALL_DOC);
        sources.put(FxTypes.DOC_ACTIONS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.annotation.GraphGuard;
                import io.github.graphmaquina.annotation.GraphHook;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.GuardContext;
                import io.github.graphmaquina.api.GuardResult;
                import io.github.graphmaquina.api.TransitionContext;
                import java.util.concurrent.CompletableFuture;
                import java.util.concurrent.CompletionStage;
                public final class DocActions {
                    @GraphAction public ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> \
                context) {
                        return ActionOutcome.ok();
                    }
                    @GraphAction public CompletionStage<ActionOutcome> \
                archive(TransitionContext<Doc, DocStatus, DocTransition> context) {
                        return CompletableFuture.completedFuture(ActionOutcome.ok());
                    }
                    @GraphGuard public GuardResult approved(GuardContext<Doc, DocStatus, DocTransition> context) {
                        return GuardResult.pass();
                    }
                    @GraphHook public void notified(Doc doc) { }
                }
                """);
        return sources;
    }

    /**
     * A machine that watches another one: {@code Docs} follows the pages of a document and publishes it,
     * {@code Pages} finishes one page, and {@code Library} holds both, so the watch runs against the peer
     * machine of its own set.
     *
     * <p>The watch declares its two rules in order, an explicit condition first and a filter over the peers'
     * states second, so the first rule that holds is the one the engine applies. The condition is declared
     * twice on its host, once marked and once not, with only the marked declaration taking an {@code Iterable}:
     * whichever of the two the generated code calls records {@code "marked"} or {@code "unmarked"} in
     * {@code selected}, so a test can tell which method really ran instead of reading the generated source.</p>
     */
    static Map<TypeName, String> watching() {
        return watching(Peers.PAGES, WATCH);
    }

    /**
     * The same fixture with {@code peers} in place of its {@code @GraphPeers} declaration and {@code watchSource} in
     * place of its watch, so a test varies exactly the pair and the watch it is about.
     */
    static Map<TypeName, String> watching(Peers peers, String watchSource) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putWatchingEnums(sources);
        putWatchingEntities(sources);
        sources.put(FxTypes.DOC_ACTIONS, DOC_ACTIONS.formatted(Fixtures.HOST_DECLARATION));
        putWatchingMachines(sources, peers, watchSource);
        return sources;
    }

    /** The states and the changes of the document and of its pages. */
    private static void putWatchingEnums(Map<TypeName, String> sources) {
        sources.put(FxTypes.DOC_STATUS, Fixtures.THREE_DOC_STATES);
        sources.put(FxTypes.DOC_TRANSITION, Fixtures.SUBMIT_OR_PUBLISH);
        sources.put(FxTypes.PAGE_STATUS, Fixtures.PAGE_STATUS);
        sources.put(FxTypes.PAGE_TRANSITION, Fixtures.PAGE_TRANSITION);
    }

    /** The document and the page that belongs to it. */
    private static void putWatchingEntities(Map<TypeName, String> sources) {
        sources.put(FxTypes.DOC, """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                import java.util.ArrayList;
                import java.util.Collection;
                import java.util.List;
                public final class Doc {
                    private final String id;
                    @GraphProperty private DocStatus status = DocStatus.DRAFT;
                    private final List<Page> pages = new ArrayList<>();
                    public Doc(String id) { this.id = id; }
                    @GraphProperty public String id() { return id; }
                    public DocStatus status() { return status; }
                    public void status(DocStatus value) { status = value; }
                    @GraphProperty public Collection<Page> pages() { return pages; }
                    void attach(Page page) { pages.add(page); }
                }
                """);
        sources.put(FxTypes.PAGE, """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                import java.util.Optional;
                public final class Page {
                    private final String id;
                    @GraphProperty private PageStatus status = PageStatus.OPEN;
                    private final Doc doc;
                    public Page(String id, Doc doc) { this.id = id; this.doc = doc; doc.attach(this); }
                    @GraphProperty public String id() { return id; }
                    public PageStatus status() { return status; }
                    public void status(PageStatus value) { status = value; }
                    @GraphProperty public Optional<Doc> doc() { return Optional.of(doc); }
                }
                """);
    }

    /** The machine of the pages, the watching facade and the set that holds both. */
    private static void putWatchingMachines(Map<TypeName, String> sources, Peers peers, String watchSource) {
        sources.put(FxTypes.PAGES, """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import static fx.PageStatus.*;
                import static fx.PageTransition.*;
                @GenerateGraphApi(reasons = Refusal.class)
                @PagesGraph.Definition(initial = OPEN, terminals = DONE,
                    state = PageRefs.Status.class, id = PageRefs.Id.class)
                @PagesGraph.StatePolicy(state = OPEN, otherwise = Refusal.PAGE_FINISHED)
                public interface Pages extends Machine<Page, PageStatus, PageTransition> {
                    @PagesGraph.Transition(id = FINISH, from = OPEN, to = DONE)
                    Outcome<Page, PageStatus, PageTransition> finish(Page page);
                }
                """);
        sources.put(FxTypes.DOCS, watchingDocs(peers, watchSource));
        sources.put(FxTypes.LIBRARY, Fixtures.LIBRARY);
    }

    /** The peers a facade {@code Docs} declares. {@link #watching()} declares the one its watch follows. */
    @Getter
    @RequiredArgsConstructor
    enum Peers {
        PAGES("@GraphPeers(Pages.class)\n"),
        PAGES_TWICE("@GraphPeers({Pages.class, Pages.class})\n"),
        PAGES_AND_NOTES("@GraphPeers({Pages.class, Notes.class})\n"),
        REVIEWS("@GraphPeers(Reviews.class)\n");

        /** The line that declares them, over the interface of the facade. */
        private final String line;
    }

    /** The watch of {@link #watching()}: a condition first, then a filter over the peers' states. */
    static final String WATCH = """
            @DocsPages.Watch(state = REVIEW, peers = DocRefs.Pages.class, owner = PageRefs.Doc.class,
                rules = {
                    @DocsPages.When(condition = DocActionsRefs.Ready.class, transition = PUBLISH),
                    @DocsPages.When(allIn = PageStatus.DONE, transition = PUBLISH)
                })
            """;

    /** A watch of the same pages that declares no rule. */
    static final String WATCH_WITHOUT_RULES = """
            @DocsPages.Watch(state = REVIEW, peers = DocRefs.Pages.class, owner = PageRefs.Doc.class, rules = {})
            """;

    /**
     * The host of {@link #watching()}, whose declaration line is the one element that varies: a class of its
     * own, or the base another one inherits these very members from.
     */
    static final String DOC_ACTIONS = """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            import io.github.graphmaquina.annotation.GraphCondition;
            import io.github.graphmaquina.api.ActionOutcome;
            import io.github.graphmaquina.api.PeerView;
            import io.github.graphmaquina.api.TransitionContext;
            import java.util.Collection;
            %s
                public String selected = "none";
                @GraphAction public ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> context) {
                    return ActionOutcome.ok();
                }
                @GraphCondition
                public boolean ready(Doc doc, Iterable<? extends Page> pages,
                        PeerView<Page, PageStatus, PageTransition> view) {
                    selected = "marked";
                    return true;
                }
                public boolean ready(Doc doc, Collection<? extends Page> pages,
                        PeerView<Page, PageStatus, PageTransition> view) {
                    selected = "unmarked";
                    return true;
                }
            }
            """;

    /** The watching facade, with {@code peers} as its pairs and {@code watchSource} the watches it uses them for. */
    private static String watchingDocs(Peers peers, String watchSource) {
        return """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.annotation.GraphPeers;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import static fx.DocStatus.*;
                import static fx.DocTransition.*;
                @GenerateGraphApi(reasons = Refusal.class)
                """ + peers.line() + """
                @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED,
                    state = DocRefs.Status.class, id = DocRefs.Id.class)
                @DocsGraph.StatePolicy(state = DRAFT, otherwise = Refusal.DRAFT_SENT_TO_REVIEW)
                @DocsGraph.StatePolicy(state = REVIEW, otherwise = Refusal.PAGES_DECIDE_PUBLICATION)
                """ + watchSource + """
                public interface Docs extends Machine<Doc, DocStatus, DocTransition> {
                    @DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)
                    Outcome<Doc, DocStatus, DocTransition> submit(Doc doc);
                    @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED, \
                action = DocActionsRefs.Publish.class)
                    Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
                }
                """;
    }

    /** Makes {@code Page} a generic class in the sources of {@link #watching()}, which then name its strings' one. */
    static void makePagesGeneric(Map<TypeName, String> sources) {
        sources.put(FxTypes.PAGE, sources.get(FxTypes.PAGE)
                .replace("public final class Page {", "public final class Page<T> {"));
        sources.put(FxTypes.DOC, sources.get(FxTypes.DOC).replace("List<Page>", "List<Page<String>>")
                .replace("Collection<Page>", "Collection<Page<String>>")
                .replace("void attach(Page page)", "void attach(Page<String> page)"));
        sources.put(FxTypes.PAGES, sources.get(FxTypes.PAGES)
                .replace(FacadeTexts.PAGES_MACHINE.value(), "Machine<Page<String>, PageStatus, PageTransition>")
                .replace("Outcome<Page, PageStatus, PageTransition> finish(Page page)",
                        "Outcome<Page<String>, PageStatus, PageTransition> finish(Page<String> page)"));
        sources.put(FxTypes.DOC_ACTIONS, sources.get(FxTypes.DOC_ACTIONS)
                .replace("Iterable<? extends Page>", "Iterable<? extends Page<String>>")
                .replace("Collection<? extends Page>", "Collection<? extends Page<String>>")
                .replace("PeerView<Page, PageStatus, PageTransition>",
                        "PeerView<Page<String>, PageStatus, PageTransition>"));
    }

    /** The domain with a facade carrying {@code header} over its declaration and {@code members} inside it. */
    static Map<TypeName, String> graph(FacadeHeader header, FacadeMembers members) {
        Map<TypeName, String> sources = domain();
        sources.put(FxTypes.DOCS, docs(header, members));
        return sources;
    }

    /**
     * One facade. The states and the identifiers are imported by name so the header reads as the declaration
     * does, and the vocabulary generated for it is always spelled {@code DocsGraph}.
     */
    static String docs(FacadeHeader header, FacadeMembers members) {
        return """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.annotation.Timeout;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import static fx.DocStatus.*;
                import static fx.DocTransition.*;
                @GenerateGraphApi(reasons = Refusal.class)
                """ + header + FacadeTexts.OPENING
                + members + "}\n";
    }

    /** The operations of the fixture, publishing with the synchronous action and {@code elements} after it. */
    static FacadeMembers operations(EdgeElements elements) {
        return new FacadeMembers(FacadeTexts.SUBMIT + "    " + FacadeTexts.publishEdge(elements) + "\n"
                + FacadeTexts.PUBLISH_LINE);
    }

    /** The same operations, publishing with the asynchronous action. */
    static FacadeMembers archive(EdgeElements elements) {
        return operations(elements).replace(FacadeTexts.PUBLISH_ACTION, FacadeTexts.ARCHIVE_ACTION);
    }

    /** Declares {@code membersSource} in the {@code Doc} of {@code sources}, those of {@link #watching()}. */
    static void addDocMembers(Map<TypeName, String> sources, String membersSource) {
        String attach = "    void attach(Page page)";
        sources.put(FxTypes.DOC, sources.get(FxTypes.DOC).replace(attach, membersSource + attach));
    }
}
