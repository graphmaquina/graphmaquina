package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.Machine;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.OutcomeCode;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.HookName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.runtime.StateMachines;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The companion generated for a machine: what its source writes for the key, the graph and the operations, how it
 * keeps a strict build green and its parameter names apart, and that the graph it builds and the operations it
 * implements run.
 */
class MachineGenerationTest {

    private static final MemberName AUTO_PUBLISH = new MemberName("autoPublish");
    private static final MemberName SUBMIT = new MemberName("submit");

    /**
     * {@code Docs} of a compilation, loaded: an instance of its action host, the graph its companion binds to it, the
     * companion's facade over that graph, and a new document.
     */
    private record LoadedDocs(Object actions, GraphDefinition<Object, ?, ?> graph, Object facade, Object doc) {

        private static LoadedDocs of(Compilation.Result result) throws ReflectiveOperationException {
            Class<?> host = result.load(FxTypes.DOC_ACTIONS);
            Object actions = host.getConstructor().newInstance();
            Class<?> companion = result.load(FxTypes.DOCS_RUNTIME);
            @SuppressWarnings("unchecked")
            GraphDefinition<Object, ?, ?> graph =
                    (GraphDefinition<Object, ?, ?>) companion.getMethod(CompanionMembers.GRAPH.value(), host)
                            .invoke(null, actions);
            Class<?> entity = result.load(FxTypes.DOC);
            Object facade = companion.getConstructor(StateMachine.class).newInstance(machine(graph,
                    entity.getMethod("getStatus"), entity.getMethod("setStatus", result.load(FxTypes.DOC_STATUS))));
            return new LoadedDocs(actions, graph, facade, entity.getConstructor(String.class).newInstance("d1"));
        }

        /** What the operation {@code operation} of the facade answers for the document. */
        private Object call(MemberName operation) throws ReflectiveOperationException {
            return facade.getClass().getMethod(operation.value(), doc.getClass()).invoke(facade, doc);
        }

        /** The name of the state the document is in. */
        private String status() throws ReflectiveOperationException {
            return doc.getClass().getMethod("getStatus").invoke(doc).toString();
        }

        /** What the host recorded of the methods that ran. */
        private Object calls() throws ReflectiveOperationException {
            return actions.getClass().getField("calls").get(actions);
        }
    }

    /** The name of the entity a machine is over, and those the parameters of its condition's lambda must have. */
    @RequiredArgsConstructor
    private enum WatchedEntity {

        PEERS(new SimpleName("Peers"), "peers, peers2, view"),
        VIEW(new SimpleName("View"), "view, peers, view2");

        private final SimpleName type;
        private final String parameters;
    }

    @Test
    void generatesTheCompanionWithGraphFacadeAndKey() {
        Compilation.Result result = Compilation.compileTyped(Fixtures.validDocs());
        assertTrue(result.success(), result.describe());
        assertTrue(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
        String source = result.generated(FxTypes.DOCS_RUNTIME);
        assertTrue(source.contains("public final class DocsRuntime implements Docs"), source);
        assertTrue(source.contains("MachineKey<Doc, DocStatus, DocTransition> KEY = MachineKey.of(Doc.class,"
                + " DocStatus.class, DocTransition.class)"), source);
        assertTrue(source.contains(
                "public static GraphDefinition<Doc, DocStatus, DocTransition> graph(DocActions docActions)"), source);
        assertTrue(source.contains(".statePolicy(DocStatus.DRAFT, \"a draft is sent to review\")"), source);
        assertTrue(source.contains(".transition(DocTransition.PUBLISH, DocStatus.REVIEW, DocStatus.PUBLISHED)"
                + ".action(new ActionName(\"publish\"), (context) -> docActions.publish(context))"), source);
        assertTrue(source.contains(".guard(new GuardName(\"approved\"), (context) -> docActions.approved(context))"),
                source);
        assertTrue(source.contains(".onFailure(DocTransition.RETURN)"), source);
        assertTrue(source.contains(".afterCommit(new HookName(\"notify\"), (doc) -> docActions.notify(doc))"), source);
        assertTrue(source.contains(".asyncAction(new ActionName(\"archive\"),"
                + " (context) -> docActions.archiveAsync(context))"), source);
        assertTrue(source.contains(".timeout(Duration.parse(\"PT2S\"))"), source);
        assertTrue(source.contains(".endTransition()"), source);
        assertTrue(source.contains("return stateMachine.execute(doc, DocTransition.SUBMIT);"), source);
        assertTrue(source.contains("import io.github.graphmaquina.annotation.internal.GeneratedCompanion;"), source);
        assertTrue(source.contains("\n@GeneratedCompanion\n"), source);
        assertFalse(source.contains("javax.annotation.processing.Generated"), source);
    }

    /**
     * Deprecating a bound member is an ordinary step of a migration. The companions call such members where
     * the author cannot suppress anything, and the build compiles them with {@code -Xlint:all -Werror}, so
     * neither a {@code [deprecation]} nor a {@code [removal]} warning may come out of them.
     */
    @Test
    void deprecatedMembersTheCompanionsCallKeepAStrictBuildGreen() {
        Map<TypeName, String> sources = Fixtures.withLibrary(Fixtures.DOCS_HEADER.with(Fixtures.DOCS_WATCH),
                Fixtures.DOCS_BODY, Fixtures.LIBRARY);
        sources.put(FxTypes.DOC_ACTIONS, sources.get(FxTypes.DOC_ACTIONS)
                .replace("@GraphAction public ActionOutcome publish(",
                        "@Deprecated(since = \"2\", forRemoval = true) @GraphAction public ActionOutcome publish(")
                .replace("@GraphGuard public GuardResult approved(",
                        "@Deprecated @GraphGuard public GuardResult approved("));
        sources.put(FxTypes.DOC, sources.get(FxTypes.DOC)
                .replace("public void setStatus(", "@Deprecated public void setStatus("));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
        assertTrue(result.generated(FxTypes.DOCS_RUNTIME)
                .contains("@SuppressWarnings({\"deprecation\", \"removal\", \"rawtypes\"})\n"
                        + "public final class DocsRuntime"),
                result.generated(FxTypes.DOCS_RUNTIME));
        assertTrue(result.generated(FxTypes.LIBRARY_RUNTIME)
                .contains("@SuppressWarnings({\"deprecation\", \"removal\", \"rawtypes\"})\n"
                        + "public final class LibraryRuntime"),
                result.generated(FxTypes.LIBRARY_RUNTIME));
    }

    /**
     * A raw type the author writes and suppresses in a declaration they own, as the input of an operation or as an
     * entity that is an inner class of a generic class used raw, is written back by the companions, where the author
     * cannot suppress anything, so neither a companion nor a set compiled with {@code -Xlint:all -Werror} may warn
     * about it.
     */
    @Test
    void rawTypesTheAuthorSuppressesKeepAStrictBuildGreen() {
        for (String input : List.of("java.util.List", "Class", "java.util.List<Comparable>")) {
            Map<TypeName, String> sources = TypedFixtures.minimal();
            String declared = "Outcome<Doc, DocStatus, DocTransition> publish(Doc doc";
            sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(declared + ");",
                    "@SuppressWarnings(\"rawtypes\")\n    " + declared + ", " + input + " input);"));

            Compilation.Result result = Compilation.compileTyped(sources);

            assertTrue(result.success(), input + "\n" + result.describe());
        }
        Map<TypeName, String> inner = new LinkedHashMap<>();
        inner.put(FxTypes.DOC_STATUS, Fixtures.THREE_DOC_STATES);
        inner.put(FxTypes.DOC_TRANSITION, "package fx;\npublic enum DocTransition { SUBMIT, PUBLISH }\n");
        inner.put(new TypeName("fx.Store"), """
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
                """);
        inner.put(FxTypes.DOCS, """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import static fx.DocStatus.*;
                import static fx.DocTransition.*;
                @GenerateGraphApi
                @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED,
                    state = StoreDocRefs.Status.class, id = StoreDocRefs.Id.class)
                @DocsGraph.StatePolicy(state = DRAFT, otherwise = "submit first")
                @DocsGraph.StatePolicy(state = REVIEW, otherwise = "publish next")
                @SuppressWarnings("rawtypes")
                public interface Docs extends Machine<Store.Doc, DocStatus, DocTransition> {
                    @DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)
                    Outcome<Store.Doc, DocStatus, DocTransition> submit(Store.Doc doc);
                    @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED)
                    Outcome<Store.Doc, DocStatus, DocTransition> publish(Store.Doc doc);
                }
                """);
        inner.put(FxTypes.LIBRARY, Fixtures.LIBRARY.replace(FacadeTexts.PAGES_ACCESSOR, ""));

        Compilation.Result result = Compilation.compileTyped(inner);

        assertTrue(result.success(), result.describe());
    }

    /**
     * Deprecating a type the generated files name is as ordinary a step: a host, the machine, its state enum or the
     * machine it watches. The vocabularies and the references containers the generator writes name such a type where
     * the author cannot suppress anything, and the build compiles them with {@code -Xlint:all -Werror}, so neither a
     * {@code [deprecation]} nor a {@code [removal]} warning may come out of them either; the author suppresses the
     * warnings of the sources they own that name the type, listed beside it. The machine names its states qualified,
     * since no annotation suppresses what javac says about a static import of a deprecated enum.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "fx.DocActions | ''",
        "fx.Docs | fx.Library",
        "fx.DocStatus | fx.Doc fx.DocActions fx.Docs",
        "fx.Pages | fx.Docs fx.Library"})
    void deprecatedTypesTheGeneratedFilesNameKeepAStrictBuildGreen(TypeName deprecated, String users) {
        for (String deprecation : List.of("@Deprecated", "@Deprecated(since = \"2\", forRemoval = true)")) {
            Map<TypeName, String> sources = Fixtures.withLibrary(Fixtures.DOCS_HEADER.with(Fixtures.DOCS_WATCH),
                    Fixtures.DOCS_BODY, Fixtures.LIBRARY);
            sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace("import static fx.DocStatus.*;\n", "")
                    .replaceAll("\\b(DRAFT|REVIEW|PUBLISHED|ARCHIVED)\\b", "DocStatus.$1"));
            annotate(sources, deprecated, deprecation);
            for (String user : users.split(" ")) {
                if (!user.isEmpty()) {
                    annotate(sources, new TypeName(user), "@SuppressWarnings({\"deprecation\", \"removal\"})");
                }
            }

            Compilation.Result result = Compilation.compileTyped(sources);

            assertTrue(result.success(), deprecation + " " + deprecated + "\n" + result.describe());
        }
    }

    /** Writes {@code annotation} on the top-level type the source of {@code type} declares, before its modifiers. */
    private static void annotate(Map<TypeName, String> sources, TypeName type, String annotation) {
        String source = sources.get(type);
        int declaration = source.indexOf("\npublic ") + 1;
        sources.put(type, source.substring(0, declaration) + annotation + "\n" + source.substring(declaration));
    }

    /**
     * Two operations reaching the same destination from the same origin. Each one executes its own identifier
     * and neither is expressed as a destination, so nothing in the companion can substitute one for the other.
     */
    @Test
    void twoOperationsReachingOneDestinationEachExecuteTheirOwnIdentifier() {
        Compilation.Result result = Compilation.compileTyped(
                Fixtures.withDocs(Fixtures.DOCS_HEADER, Fixtures.DOCS_BODY.with(Fixtures.AUTO_PUBLISH)));
        assertTrue(result.success(), result.describe());
        String source = result.generated(FxTypes.DOCS_RUNTIME);

        assertTrue(source.contains("stateMachine.execute(doc, DocTransition.PUBLISH)"));
        assertTrue(source.contains("stateMachine.execute(doc, DocTransition.AUTO_PUBLISH)"));

        assertTrue(source.contains(".transition(DocTransition.AUTO_PUBLISH, DocStatus.REVIEW, DocStatus.PUBLISHED)"
                + ".action(new ActionName(\"autoPublish\"),"
                + " (context) -> docActions.autoPublish(context)).endTransition()"), source);
    }

    /**
     * The companion implements advance by handing it to the state machine: on a doc whose state has no automatic
     * edge, the facade answers the state machine's Ignored of NO_AUTOMATIC_TRANSITION.
     */
    @Test
    void theGeneratedFacadeDelegatesAdvance() throws Exception {
        Compilation.Result result = Compilation.compileTyped(Fixtures.validDocs());
        assertTrue(result.success(), result.describe());
        String source = result.generated(FxTypes.DOCS_RUNTIME);
        assertTrue(source.contains("@Override\n    public Outcome<Doc, DocStatus, DocTransition> advance(Doc doc) {"
                + " return stateMachine.advance(doc); }"), source);
        Outcome<?, ?, ?> outcome = (Outcome<?, ?, ?>) LoadedDocs.of(result).call(new MemberName("advance"));
        assertEquals(OutcomeCode.NO_AUTOMATIC_TRANSITION, outcome.code());
        assertEquals("DRAFT", outcome.recordedState().toString());
    }

    /**
     * The generated facade dispatches by identity for real: the fixture is loaded through the compilation's own
     * ClassLoader, and calling {@code autoPublish} runs the action that operation names and not the one the
     * parallel edge to the same destination names.
     */
    @Test
    void autoPublishRunsItsOwnActionThroughTheGeneratedFacade() throws Exception {
        Compilation.Result result = Compilation.compileTyped(
                Fixtures.withDocs(Fixtures.DOCS_HEADER, Fixtures.DOCS_BODY.with(Fixtures.AUTO_PUBLISH)));
        assertTrue(result.success(), result.describe());
        LoadedDocs docs = LoadedDocs.of(result);
        assertInstanceOf(Outcome.Applied.class, docs.call(SUBMIT));
        assertInstanceOf(Outcome.Applied.class, docs.call(AUTO_PUBLISH));

        assertEquals("PUBLISHED", docs.status());
        assertEquals(List.of("autoPublish"), docs.calls());
    }

    @Test
    void staticGuardsNeedNoInstanceAndRejectAndWatchAreEmitted() {
        Compilation.Result result = Compilation.compileTyped(Fixtures.withPages(
                Fixtures.DOCS_HEADER.with(Fixtures.DOCS_WATCH
                        + "@DocsGraph.Reject(from = DRAFT, transition = ARCHIVE, reason = \"never\")\n"),
                Fixtures.DOCS_BODY.replace("guards = DocActionsRefs.Approved.class",
                        "guards = DocActionsRefs.Ready.class")));
        assertTrue(result.success(), result.describe());
        String source = result.generated(FxTypes.DOCS_RUNTIME);
        assertTrue(source.contains(".guard(new GuardName(\"ready\"), (context) -> DocActions.ready(context))"), source);
        assertTrue(source.contains(".reject(DocStatus.DRAFT, DocTransition.ARCHIVE, \"never\")"), source);
        assertTrue(source.contains(".watch(DocStatus.REVIEW, MachineKey.of(Page.class, PageStatus.class,"
                + " PageTransition.class), (Doc doc) -> doc.getPages(), (Page page) -> page.doc())"), source);
        assertTrue(source.contains(".when(WatchCondition.allIn(PageStatus.DONE)).execute(DocTransition.PUBLISH)"),
                source);
        assertTrue(source.contains(".endWatch()"), source);
        assertTrue(result.hasGenerated(FxTypes.PAGES_RUNTIME), result.describe());
    }

    /**
     * An operation of the companion takes its parameters under the names the facade's method declares, and the
     * NullPointerException it throws for a null entity or input names that parameter as declared. A declared name the
     * companion already uses, here that of its field {@code stateMachine}, is suffixed in the source only.
     */
    @Test
    void anOperationTakesItsParametersUnderTheNamesTheFacadeDeclares() throws Exception {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.DOC_TRANSITION, "package fx; public enum DocTransition { PUBLISH, AUTO_PUBLISH }");
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace("publish(Doc doc);", """
                publish(Doc theDocument, String theReason);
                    @DocsGraph.Transition(id = AUTO_PUBLISH, from = DRAFT, to = PUBLISHED)
                    Outcome<Doc, DocStatus, DocTransition> autoPublish(Doc stateMachine);
                """));
        sources.put(FxTypes.CONSUMER, """
                package fx;
                import io.github.graphmaquina.runtime.StateMachines;
                import java.util.ArrayList;
                import java.util.List;
                public final class Consumer {
                    public static List<String> refusals() {
                        Docs docs = new DocsRuntime(StateMachines.from(DocsRuntime.graph(new DocActions()))
                                .state(Doc::status, Doc::status).build());
                        List<String> messages = new ArrayList<>();
                        for (Runnable call : List.<Runnable>of(() -> docs.publish(null, "late"),
                                () -> docs.publish(new Doc(), null), () -> docs.autoPublish(null))) {
                            try {
                                call.run();
                                messages.add("accepted");
                            } catch (NullPointerException refused) {
                                messages.add(refused.getMessage());
                            }
                        }
                        return messages;
                    }
                }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
        String source = result.generated(FxTypes.DOCS_RUNTIME);
        assertTrue(source.contains("publish(Doc theDocument, java.lang.String theReason) {"), source);
        assertTrue(source.contains("Objects.requireNonNull(theDocument, \"theDocument\");"), source);
        assertTrue(source.contains("Objects.requireNonNull(theReason, \"theReason\");"), source);
        assertTrue(source.contains("return stateMachine.execute(theDocument, DocTransition.PUBLISH, theReason);"),
                source);
        assertTrue(source.contains("autoPublish(Doc stateMachine2) {"), source);
        assertTrue(source.contains("Objects.requireNonNull(stateMachine2, \"stateMachine\");"), source);
        assertTrue(source.contains("return stateMachine.execute(stateMachine2, DocTransition.AUTO_PUBLISH);"),
                source);
        assertEquals(List.of("theDocument", "theReason", "stateMachine"),
                result.load(FxTypes.CONSUMER).getMethod("refusals").invoke(null));
    }

    @Test
    void namesTheParametersOfAConditionLambdaApartFromEachOther() {
        for (WatchedEntity entity : WatchedEntity.values()) {
            Compilation.Result result = Compilation.compileTyped(watched(entity.type));

            assertTrue(result.success(), result.describe());
            String source = result.generated(new TypeName("fx.MainsRuntime"));
            assertTrue(source.contains(".when(new ConditionName(\"ready\"), (" + entity.parameters + ") -> rules.ready("
                    + entity.parameters + ")).execute(MainTransition.CLOSE)"), source);
        }
    }

    /**
     * A watching machine whose entity type is named {@code entity}, so the entity's own lambda parameter takes
     * the name one of the other two parameters of a condition would otherwise claim.
     */
    private static Map<TypeName, String> watched(SimpleName entity) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putWatchedStates(sources);
        putWatchedEntities(sources, entity);
        sources.put(new TypeName("fx.Parts"), """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import static fx.PartStatus.DONE;
                import static fx.PartStatus.OPEN;
                import static fx.PartTransition.FINISH;
                @GenerateGraphApi
                @PartsGraph.Definition(initial = OPEN, terminals = DONE, state = PartRefs.Status.class, \
                id = PartRefs.Id.class)
                @PartsGraph.StatePolicy(state = OPEN, otherwise = "a part is finished")
                public interface Parts extends Machine<Part, PartStatus, PartTransition> {
                    @PartsGraph.Transition(id = FINISH, from = OPEN, to = DONE)
                    Outcome<Part, PartStatus, PartTransition> finish(Part part);
                }
                """);
        sources.put(new TypeName("fx.Mains"), """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.annotation.GraphPeers;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import static fx.MainStatus.CLOSED;
                import static fx.MainStatus.OPEN;
                import static fx.MainTransition.CLOSE;
                @GenerateGraphApi
                @GraphPeers(Parts.class)
                @MainsGraph.Definition(initial = OPEN, terminals = CLOSED, state = %1$sRefs.Status.class, \
                id = %1$sRefs.Id.class)
                @MainsGraph.StatePolicy(state = OPEN, otherwise = "the parts decide")
                @MainsParts.Watch(state = OPEN, peers = %1$sRefs.Parts.class, owner = PartRefs.Owner.class,
                        rules = @MainsParts.When(condition = RulesRefs.Ready.class, transition = CLOSE))
                public interface Mains extends Machine<%1$s, MainStatus, MainTransition> {
                    @MainsGraph.Transition(id = CLOSE, from = OPEN, to = CLOSED)
                    Outcome<%1$s, MainStatus, MainTransition> close(%1$s entity);
                }
                """.formatted(entity));
        return sources;
    }

    /** The states and the transitions of the watching machine and of its peer. */
    private static void putWatchedStates(Map<TypeName, String> sources) {
        sources.put(new TypeName("fx.MainStatus"), """
                package fx;
                public enum MainStatus { OPEN, CLOSED }
                """);
        sources.put(new TypeName("fx.MainTransition"), """
                package fx;
                public enum MainTransition { CLOSE }
                """);
        sources.put(new TypeName("fx.PartStatus"), """
                package fx;
                public enum PartStatus { OPEN, DONE }
                """);
        sources.put(new TypeName("fx.PartTransition"), """
                package fx;
                public enum PartTransition { FINISH }
                """);
    }

    /** The entity named {@code entity}, its peer and the host of the condition that reads them both. */
    private static void putWatchedEntities(Map<TypeName, String> sources, SimpleName entity) {
        sources.put(new TypeName("fx." + entity), """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                import java.util.ArrayList;
                import java.util.List;
                public final class %s {
                    @GraphProperty private MainStatus status = MainStatus.OPEN;
                    private final List<Part> parts = new ArrayList<>();
                    @GraphProperty public String id() { return "main"; }
                    public MainStatus status() { return status; }
                    public void status(MainStatus value) { status = value; }
                    @GraphProperty public List<Part> parts() { return parts; }
                }
                """.formatted(entity));
        sources.put(new TypeName("fx.Part"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                import java.util.Optional;
                public final class Part {
                    @GraphProperty private PartStatus status = PartStatus.OPEN;
                    @GraphProperty public String id() { return "part"; }
                    public PartStatus status() { return status; }
                    public void status(PartStatus value) { status = value; }
                    @GraphProperty public Optional<%s> owner() { return Optional.empty(); }
                }
                """.formatted(entity));
        sources.put(new TypeName("fx.Rules"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphCondition;
                import io.github.graphmaquina.api.PeerView;
                import java.util.Collection;
                public final class Rules {
                    @GraphCondition
                    public boolean ready(%s entity, Collection<? extends Part> parts,
                            PeerView<Part, PartStatus, PartTransition> view) {
                        return view.allIn(parts, PartStatus.DONE);
                    }
                }
                """.formatted(entity));
    }

    @Test
    void generatedGraphBuildsAndTheFacadeRuns() throws Exception {
        Compilation.Result result = Compilation.compileTyped(Fixtures.validDocs());
        assertTrue(result.success(), result.describe());
        LoadedDocs docs = LoadedDocs.of(result);
        assertGeneratedTransitions(docs.graph());

        assertInstanceOf(Machine.class, docs.facade());
        assertInstanceOf(Outcome.Applied.class, docs.call(SUBMIT));
        assertEquals("REVIEW", docs.status());
        assertInstanceOf(Outcome.Applied.class, docs.call(new MemberName("publish")));
        assertEquals(List.of("publish", "notify:d1"), docs.calls());
        assertInstanceOf(Outcome.Applied.class, docs.call(new MemberName("archive")));
        assertEquals("ARCHIVED", docs.status());
    }

    /** The state {@code name} of the generated enum {@code states}. */
    private static <S extends Enum<S>> S constant(Class<S> states, StateName name) {
        return Enum.valueOf(states, name.value());
    }

    /** The transition {@code name} of the generated enum {@code transitions}. */
    private static <T extends Enum<T>> T constant(Class<T> transitions, TransitionName name) {
        return Enum.valueOf(transitions, name.value());
    }

    /** Narrows the generated enums through their declared types, without consulting a diagram. */
    private static <S extends Enum<S>, T extends Enum<T>> void assertGeneratedTransitions(
            GraphDefinition<Object, S, T> definition) {
        Class<S> states = definition.key().states();
        Class<T> catalog = definition.key().transitions();
        S review = constant(states, new StateName("REVIEW"));
        S published = constant(states, new StateName("PUBLISHED"));
        T publish = constant(catalog, new TransitionName("PUBLISH"));
        T returned = constant(catalog, new TransitionName("RETURN"));
        T archive = constant(catalog, TypedFixtures.ARCHIVE);
        TransitionSpec<Object, S, T> publishing = definition.findTransition(review, publish).orElseThrow();
        assertEquals(TransitionKind.ACTION, publishing.kind());
        assertEquals(new ActionName("publish"), publishing.action().orElseThrow().name());
        assertFalse(publishing.isAsync());
        assertEquals(List.of(new GuardName("approved")),
                publishing.guards().stream().map(guard -> guard.name()).toList());
        assertEquals(Optional.of(returned), publishing.onFailure());
        assertEquals(new HookName("notify"), publishing.afterCommit().orElseThrow().name());
        TransitionSpec<Object, S, T> archiving = definition.findTransition(published, archive).orElseThrow();
        assertEquals(TransitionKind.ACTION, archiving.kind());
        assertEquals(new ActionName("archive"), archiving.action().orElseThrow().name());
        assertTrue(archiving.action().orElseThrow().isAsync());
        assertEquals(Optional.of(Duration.ofSeconds(2)), archiving.timeout());
    }

    /** Builds a standalone machine over reflective accessors, with raw state types the test never names. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static StateMachine<Object, ?, ?> machine(GraphDefinition<Object, ?, ?> definition, Method getStatus,
            Method setStatus) {
        Function<Object, Enum> getter = (Object entity) -> {
            try {
                return (Enum) getStatus.invoke(entity);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        };
        BiConsumer<Object, Enum> setter = (Object entity, Enum state) -> {
            try {
                setStatus.invoke(entity, state);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        };
        StateMachines.Builder builder = StateMachines.from((GraphDefinition) definition);
        return builder.state(getter, setter).asyncTimeout(Duration.ofSeconds(5)).build();
    }
}
