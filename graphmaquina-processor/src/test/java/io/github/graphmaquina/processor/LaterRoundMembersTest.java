package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fx.Refusal;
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
 * Two machines that share an entity or a host, the second of which names an exception that another processor generates
 * in the first round. javac enters every source again for the next round, and knows only then what was generated, so a
 * machine built there is read from the members of that round, never from those listed in the first: the second machine
 * always, and the first one too when the host of both waits for a type generated beside the exception.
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

    /** The elements by which the edge of a machine runs an action and fails on what another processor generates. */
    private static final String CLOSES_OR_FAILS = ", action = PageActionsRefs.Close.class, failsOn = Broken.class";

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
        sources.put(FxTypes.NOTICES, """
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
        sources.put(FxTypes.DOCS,
                Fixtures.withPublishElements(sources.get(FxTypes.DOCS), EdgeElements.FAILS_ON_BROKEN));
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
        sources.put(FxTypes.SCENARIO, Fixtures.WATCH_SCENARIO);

        Compilation.Result result = compile(sources, Map.of(FxTypes.OVERLOADS, Fixtures.OVERLOADS));

        assertTrue(result.success(), result.describe());
        assertEquals("the condition", result.run(FxTypes.SCENARIO));
    }

    /**
     * {@code Docs} over {@code Doc} and {@code Pages} over {@code entity}, with the enums of both. The edge of each
     * names the hook {@code docs} or {@code pages}, and only that of {@code Pages} fails on a type of a later round.
     */
    private static Map<TypeName, String> machines(SimpleName entity, EdgeHook docs, EdgeHook pages) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putMachine(sources, DOC, DOC, Refusal.DOC_FINISHED, docs, "");
        putMachine(sources, PAGE, entity, Refusal.PAGE_FINISHED, pages, CLOSES_OR_FAILS);
        sources.put(new TypeName("fx.PageActions"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                public final class PageActions {
                    @GraphAction public static ActionOutcome close(TransitionContext<%s, PageStatus, PageId> context) {
                        return ActionOutcome.ok();
                    }
                }
                """.formatted(entity));
        return sources;
    }

    private static void putMachine(Map<TypeName, String> sources, SimpleName name, SimpleName entity,
            Refusal reason, EdgeHook hook, String elements) {
        TypeName states = Fixtures.FX.type(new SimpleName(name + "Status"));
        TypeName transitions = Fixtures.FX.type(new SimpleName(name + "Id"));
        sources.put(states, EnumSources.states(states, List.of(SmallMachine.OPEN, SmallMachine.DONE)));
        sources.put(transitions, EnumSources.transitions(transitions, List.of(SmallMachine.FINISH)));
        sources.put(Fixtures.FX.type(new SimpleName(name + "s")), """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                @GenerateGraphApi(reasons = Refusal.class)
                @%1$ssGraph.Definition(initial = %1$sStatus.OPEN, terminals = %1$sStatus.DONE,
                    state = %2$sRefs.%1$sStatus.class, id = %2$sRefs.Id.class)
                @%1$ssGraph.StatePolicy(state = %1$sStatus.OPEN, otherwise = Refusal.%5$s)
                public interface %1$ss extends Machine<%2$s, %1$sStatus, %1$sId> {
                    @%1$ssGraph.Transition(id = %1$sId.FINISH, from = %1$sStatus.OPEN, to = %1$sStatus.DONE%3$s%4$s)
                    Outcome<%2$s, %1$sStatus, %1$sId> finish(%2$s entity);
                }
                """.formatted(name, entity, elements, hook.element, reason));
    }

    /** The entities {@code Doc} and {@code Page}, each with the state of its own machine. */
    private static void putEntities(Map<TypeName, String> sources) {
        for (SimpleName entity : List.of(DOC, PAGE)) {
            sources.put(Fixtures.FX.type(entity), """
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

    /** Compiles {@code sources} with a processor that generates {@code Broken} and {@code generated} in round one. */
    private static Compilation.Result compile(Map<TypeName, String> sources, Map<TypeName, String> generated) {
        Map<TypeName, String> all = new LinkedHashMap<>(generated);
        all.put(FxTypes.BROKEN, Fixtures.BROKEN);
        AnotherProcessor.generates(all);
        return Compilation.compilePrepared(Compilation.prepare(sources),
                Compilation.processors(StateGraphProcessor.class, AnotherProcessor.class));
    }
}
