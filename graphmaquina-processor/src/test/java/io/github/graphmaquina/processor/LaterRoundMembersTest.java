package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * Two machines that share an entity or a host, the second of which names a text that another processor generates in the
 * first round. javac enters every source again for the next round, and knows only then what was generated, so a machine
 * built there is read from the members of that round, never from those listed in the first: the second machine always,
 * and the first one too when the host of both waits for a type generated beside the text.
 */
class LaterRoundMembersTest {

    private static final SimpleName DOC = new SimpleName("Doc");
    private static final SimpleName PAGE = new SimpleName("Page");

    /** The hook the edge of a machine names, by the element that names it. */
    @RequiredArgsConstructor
    private enum EdgeHook {

        NONE(""),
        NOTIFIED_OF_PAGE_NOTICES(", afterCommit = PageNoticesRefs.Notified.class"),
        NOTIFIED_OF_HOOKS(", afterCommit = HooksRefs.Notified.class"),
        CLOSED_OF_HOOKS(", afterCommit = HooksRefs.Closed.class");

        private final String element;
    }

    private static final String TEXTS = """
            package fx;
            public final class Texts {
                public static final String OPEN = "a page is finished";
                private Texts() { }
            }
            """;

    /** The accessors of the state of {@code Pages} are those of a generic base of the entity both machines share. */
    @Test
    void readsTheAccessorsOfAGenericBaseInTheRoundOfTheMachine() {
        Map<TypeName, String> sources = machines(DOC, EdgeHook.NONE, EdgeHook.NONE);
        sources.put(new TypeName("fx.Paged"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                public abstract class Paged<S extends Enum<S>> {
                    @GraphProperty public abstract S pageStatus();
                    public abstract void setPageStatus(S value);
                }
                """);
        sources.put(FxTypes.DOC, """
                package fx;
                import io.github.graphmaquina.annotation.GraphBindings;
                import io.github.graphmaquina.annotation.GraphProperty;
                @GraphBindings
                public abstract class Doc extends Paged<PageStatus> {
                    @GraphProperty private DocStatus docStatus = DocStatus.OPEN;
                    @GraphProperty public String id() { return "doc"; }
                    public DocStatus docStatus() { return docStatus; }
                    public void docStatus(DocStatus value) { docStatus = value; }
                }
                """);

        Compilation.Result result = compile(sources, Map.of());

        assertTrue(result.success(), result.describe());
        assertTrue(result.hasGenerated(FxTypes.PAGES_RUNTIME), result.describe());
    }

    /** The hook of {@code Pages} has its role from a contract that an interface declares over its own variable. */
    @Test
    void findsTheContractOfAnInheritedHookInTheRoundOfTheMachine() {
        Map<TypeName, String> sources = machines(PAGE, EdgeHook.NONE, EdgeHook.NOTIFIED_OF_PAGE_NOTICES);
        putEntities(sources);
        sources.put(new TypeName("fx.Notices"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphHook;
                public interface Notices<T> {
                    @GraphHook void notified(T subject);
                }
                """);
        sources.put(new TypeName("fx.BaseNotices"), """
                package fx;
                public abstract class BaseNotices<T> implements Notices<T> {
                    @Override public void notified(T subject) { }
                }
                """);
        sources.put(new TypeName("fx.PageNotices"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphBindings;
                @GraphBindings
                public final class PageNotices extends BaseNotices<Page> { }
                """);

        Compilation.Result result = compile(sources, Map.of());

        assertTrue(result.success(), result.describe());
        assertTrue(result.hasGenerated(FxTypes.PAGES_RUNTIME), result.describe());
    }

    /**
     * The hook of both machines takes an interface another processor generates: both wait for the round that knows it,
     * where it is not the entity of {@code Pages}.
     */
    @Test
    void judgesAHookByTheParameterTypeTheRoundOfTheMachineKnows() {
        Map<TypeName, String> sources = machines(PAGE, EdgeHook.NOTIFIED_OF_HOOKS, EdgeHook.NOTIFIED_OF_HOOKS);
        putEntities(sources);
        sources.put(FxTypes.DOC, sources.get(FxTypes.DOC)
                .replace("class Doc ", "class Doc implements fx.gen.Noticed "));
        sources.put(FxTypes.HOOKS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphHook;
                public final class Hooks {
                    @GraphHook public void notified(fx.gen.Noticed subject) { }
                }
                """);

        Compilation.Result result = compile(sources,
                Map.of(new TypeName("fx.gen.Noticed"), "package fx.gen;\npublic interface Noticed { }\n"));

        assertTrue(result.errors().contains("[" + DiagnosticCode.SG505 + "] no exported hook named notified on"
                + " fx.Hooks has the signature this machine needs; expected void notified(Page) or void notified(Page,"
                + " CommitContext<PageStatus, PageId>)"), result.describe());
    }

    /**
     * The hook of both machines throws an exception another processor generates, which nothing waits for: the first
     * companion catches whatever the hook throws, and the second the exceptions it is known to throw by then.
     */
    @Test
    void readsWhatAHookThrowsInTheRoundOfTheMachine() {
        Map<TypeName, String> sources = machines(PAGE, EdgeHook.CLOSED_OF_HOOKS, EdgeHook.NOTIFIED_OF_HOOKS);
        putEntities(sources);
        sources.put(FxTypes.HOOKS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphHook;
                public final class Hooks {
                    @GraphHook public void closed(Doc doc) throws fx.gen.Unsent { }
                    @GraphHook public void notified(Page page) throws fx.gen.Unsent { }
                }
                """);

        Compilation.Result result = compile(sources,
                Map.of(new TypeName("fx.gen.Unsent"), "package fx.gen;\npublic class Unsent extends Exception { }\n"));

        assertTrue(result.success(), result.describe());
        assertTrue(result.generated(FxTypes.DOCS_RUNTIME).contains("catch (Throwable "), result.describe());
        assertTrue(result.generated(FxTypes.PAGES_RUNTIME).contains("catch (Exception "), result.describe());
    }

    /**
     * The host of both machines extends a class another processor generates, which overloads the condition of one with
     * a parameter closer to what the companion passes: the companion, written in the round that knows the overload,
     * still calls the condition.
     */
    @Test
    void keepsAConditionSelectedBesideAnOverloadTheRoundOfTheMachineBrings() throws Exception {
        Map<TypeName, String> sources = TypedFixtures.watching();
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace("@DocsGraph.Definition",
                "@DocsGraph.Reject(from = DRAFT, transition = PUBLISH, reason = Texts.OPEN)\n@DocsGraph.Definition"));
        sources.put(FxTypes.PAGES, sources.get(FxTypes.PAGES).replace("to = DONE)",
                "to = DONE, afterCommit = DocActionsRefs.Finished.class)"));
        sources.put(FxTypes.DOC_ACTIONS, """
                package fx;
                import io.github.graphmaquina.annotation.*;
                import io.github.graphmaquina.api.*;
                public final class DocActions extends fx.gen.Overloads {
                    @GraphAction public ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> \
                context) {
                        return ActionOutcome.ok();
                    }
                    @GraphHook public void finished(Page page) { }
                    @GraphCondition public boolean ready(Doc doc, Iterable<? extends Page> pages,
                            PeerView<Page, PageStatus, PageTransition> view) {
                        selected = "the condition";
                        return true;
                    }
                }
                """);
        putScenario(sources);

        Compilation.Result result = compile(sources, Map.of(new TypeName("fx.gen.Overloads"), """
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
                """));

        assertTrue(result.success(), result.describe());
        assertEquals("the condition", result.run(FxTypes.SCENARIO));
    }

    /** A run that submits a document with one open page and reads which method its host says the watch called. */
    private static void putScenario(Map<TypeName, String> sources) {
        sources.put(FxTypes.SCENARIO, """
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
                """);
    }

    /**
     * {@code Docs} over {@code Doc} and {@code Pages} over {@code entity}, with the enums of both. The edge of each
     * names the hook {@code docs} or {@code pages}, and only the policy of {@code Pages} names a text of a later round.
     */
    private static Map<TypeName, String> machines(SimpleName entity, EdgeHook docs, EdgeHook pages) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putMachine(sources, DOC, DOC, docs, "\"a doc is finished\"");
        putMachine(sources, PAGE, entity, pages, "Texts.OPEN");
        return sources;
    }

    private static void putMachine(Map<TypeName, String> sources, SimpleName name, SimpleName entity,
            EdgeHook hook, String policy) {
        sources.put(new TypeName("fx." + name + "Status"),
                "package fx;\npublic enum " + name + "Status { OPEN, DONE }\n");
        sources.put(new TypeName("fx." + name + "Id"), "package fx;\npublic enum " + name + "Id { FINISH }\n");
        sources.put(new TypeName("fx." + name + "s"), """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                @GenerateGraphApi
                @%1$ssGraph.Definition(initial = %1$sStatus.OPEN, terminals = %1$sStatus.DONE,
                    state = %2$sRefs.%1$sStatus.class, id = %2$sRefs.Id.class)
                @%1$ssGraph.StatePolicy(state = %1$sStatus.OPEN, otherwise = %3$s)
                public interface %1$ss extends Machine<%2$s, %1$sStatus, %1$sId> {
                    @%1$ssGraph.Transition(id = %1$sId.FINISH, from = %1$sStatus.OPEN, to = %1$sStatus.DONE%4$s)
                    Outcome<%2$s, %1$sStatus, %1$sId> finish(%2$s entity);
                }
                """.formatted(name, entity, policy, hook.element));
    }

    /** The entities {@code Doc} and {@code Page}, each with the state of its own machine. */
    private static void putEntities(Map<TypeName, String> sources) {
        for (SimpleName entity : List.of(DOC, PAGE)) {
            sources.put(new TypeName("fx." + entity), """
                    package fx;
                    import io.github.graphmaquina.annotation.GraphProperty;
                    public final class %1$s {
                        @GraphProperty private %1$sStatus %2$sStatus = %1$sStatus.OPEN;
                        @GraphProperty public String id() { return "one"; }
                        public %1$sStatus %2$sStatus() { return %2$sStatus; }
                        public void %2$sStatus(%1$sStatus value) { %2$sStatus = value; }
                    }
                    """.formatted(entity, entity.value().toLowerCase(Locale.ROOT)));
        }
    }

    /** Compiles {@code sources} with a processor that generates {@code Texts} and {@code generated} in round one. */
    private static Compilation.Result compile(Map<TypeName, String> sources, Map<TypeName, String> generated) {
        Map<TypeName, String> all = new LinkedHashMap<>(generated);
        all.put(new TypeName("fx.Texts"), TEXTS);
        AnotherProcessor.generates(all);
        return Compilation.compilePrepared(Compilation.prepare(sources),
                Compilation.processors(StateGraphProcessor.class, AnotherProcessor.class));
    }
}
