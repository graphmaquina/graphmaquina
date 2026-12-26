package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.annotation.internal.DiagnosticCode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Two machines built in different rounds that share an entity or a host: {@code Docs} in the first round, and
 * {@code Pages} in the second, which brings the text its policy names. javac enters every source again in between, and
 * knows only then what another processor generated, so {@code Pages} is read from the members of its own round, never
 * from those listed for {@code Docs}.
 */
class LaterRoundMembersTest {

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
        Map<String, String> sources = machines("Doc", "", "");
        sources.put("fx.Paged", """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                public abstract class Paged<S extends Enum<S>> {
                    @GraphProperty public abstract S pageStatus();
                    public abstract void setPageStatus(S value);
                }
                """);
        sources.put("fx.Doc", """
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
        assertTrue(result.hasGenerated("fx.PagesRuntime"), result.describe());
    }

    /** The hook of {@code Pages} has its role from a contract that an interface declares over its own variable. */
    @Test
    void findsTheContractOfAnInheritedHookInTheRoundOfTheMachine() {
        Map<String, String> sources = machines("Page", "", ", afterCommit = PageNoticesRefs.Notified.class");
        putEntities(sources);
        sources.put("fx.Notices", """
                package fx;
                import io.github.graphmaquina.annotation.GraphHook;
                public interface Notices<T> {
                    @GraphHook void notified(T subject);
                }
                """);
        sources.put("fx.BaseNotices", """
                package fx;
                public abstract class BaseNotices<T> implements Notices<T> {
                    @Override public void notified(T subject) { }
                }
                """);
        sources.put("fx.PageNotices", """
                package fx;
                import io.github.graphmaquina.annotation.GraphBindings;
                @GraphBindings
                public final class PageNotices extends BaseNotices<Page> { }
                """);

        Compilation.Result result = compile(sources, Map.of());

        assertTrue(result.success(), result.describe());
        assertTrue(result.hasGenerated("fx.PagesRuntime"), result.describe());
    }

    /**
     * The hook takes an interface another processor generates, which the first round cannot judge the entity of
     * {@code Docs} by; the second can, and the entity of {@code Pages} does not implement it.
     */
    @Test
    void judgesAHookByTheParameterTypeTheRoundOfTheMachineKnows() {
        String hook = ", afterCommit = HooksRefs.Notified.class";
        Map<String, String> sources = machines("Page", hook, hook);
        putEntities(sources);
        sources.put("fx.Doc", sources.get("fx.Doc").replace("class Doc ", "class Doc implements fx.gen.Noticed "));
        sources.put("fx.Hooks", """
                package fx;
                import io.github.graphmaquina.annotation.GraphHook;
                public final class Hooks {
                    @GraphHook public void notified(fx.gen.Noticed subject) { }
                }
                """);

        Compilation.Result result = compile(sources,
                Map.of("fx.gen.Noticed", "package fx.gen;\npublic interface Noticed { }\n"));

        assertEquals(List.of("[" + DiagnosticCode.SG505 + "] no exported hook named notified on fx.Hooks has the"
                + " signature this machine needs; expected void notified(Page) or void notified(Page,"
                + " CommitContext<PageStatus, PageId>)"), result.errors(), result.describe());
    }

    /**
     * The host of both machines extends a class another processor generates, which overloads the condition of the
     * second with a parameter closer to what the companion passes: the companion still calls the condition.
     */
    @Test
    void keepsAConditionSelectedBesideAnOverloadTheRoundOfTheMachineBrings() throws Exception {
        Map<String, String> sources = TypedFixtures.watching();
        sources.put("fx.Docs", sources.get("fx.Docs").replace("@DocsGraph.Definition",
                "@DocsGraph.Reject(from = DRAFT, transition = PUBLISH, reason = Texts.OPEN)\n@DocsGraph.Definition"));
        sources.put("fx.Pages", sources.get("fx.Pages").replace("to = DONE)",
                "to = DONE, afterCommit = DocActionsRefs.Finished.class)"));
        sources.put("fx.DocActions", """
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

        Compilation.Result result = compile(sources, Map.of("fx.gen.Overloads", """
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
        assertEquals("the condition", result.load("fx.Scenario").getMethod("run").invoke(null));
    }

    /** A run that submits a document with one open page and reads which method its host says the watch called. */
    private static void putScenario(Map<String, String> sources) {
        sources.put("fx.Scenario", """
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
     * ends with {@code docs} or {@code pages}, and only the policy of {@code Pages} names a text of a later round.
     */
    private static Map<String, String> machines(String entity, String docs, String pages) {
        Map<String, String> sources = new LinkedHashMap<>();
        putMachine(sources, "Doc", "Doc", docs, "\"a doc is finished\"");
        putMachine(sources, "Page", entity, pages, "Texts.OPEN");
        return sources;
    }

    private static void putMachine(Map<String, String> sources, String name, String entity, String edge,
            String policy) {
        sources.put("fx." + name + "Status", "package fx;\npublic enum " + name + "Status { OPEN, DONE }\n");
        sources.put("fx." + name + "Id", "package fx;\npublic enum " + name + "Id { FINISH }\n");
        sources.put("fx." + name + "s", """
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
                """.formatted(name, entity, policy, edge));
    }

    /** The entities {@code Doc} and {@code Page}, each with the state of its own machine. */
    private static void putEntities(Map<String, String> sources) {
        for (String entity : List.of("Doc", "Page")) {
            sources.put("fx." + entity, """
                    package fx;
                    import io.github.graphmaquina.annotation.GraphProperty;
                    public final class %1$s {
                        @GraphProperty private %1$sStatus %2$sStatus = %1$sStatus.OPEN;
                        @GraphProperty public String id() { return "one"; }
                        public %1$sStatus %2$sStatus() { return %2$sStatus; }
                        public void %2$sStatus(%1$sStatus value) { %2$sStatus = value; }
                    }
                    """.formatted(entity, entity.toLowerCase(Locale.ROOT)));
        }
    }

    /** Compiles {@code sources} with a processor that generates {@code Texts} and {@code generated} in round one. */
    private static Compilation.Result compile(Map<String, String> sources, Map<String, String> generated) {
        Map<String, String> all = new LinkedHashMap<>(generated);
        all.put("fx.Texts", TEXTS);
        AnotherProcessor.generates(all);
        return Compilation.compilePrepared(Compilation.prepare(sources), List.of("-processor",
                StateGraphProcessor.class.getName() + "," + AnotherProcessor.class.getName()));
    }
}
