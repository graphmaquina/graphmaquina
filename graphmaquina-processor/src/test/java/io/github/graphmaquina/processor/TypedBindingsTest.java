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
 * A symbol names one family of declarations; the role it is used as decides which member of that family the
 * generated code calls. The resolver answers with the effective declaration of the concrete host, never with
 * whatever {@code getAllMembers} happens to return first.
 */
class TypedBindingsTest {

    private static final TypeName CONCRETE_PUBLISH = new TypeName("fx.ConcreteActionsRefs.Publish");
    private static final TypeName CONDITIONS_READY = new TypeName("fx.ConditionsRefs.Ready");
    private static final TypeName OVERLOADS_RUN = new TypeName("fx.OverloadsRefs.Run");
    private static final TypeName OVERLOADS_READY = new TypeName("fx.OverloadsRefs.Ready");
    private static final TypeName FAKE = new TypeName("fx.Fake");
    private static final TypeName NOTE = new TypeName("fx.Note");
    private static final TypeName NOTE_STATUS = new TypeName("fx.NoteStatus");
    private static final TypeName NOTE_TRANSITION = new TypeName("fx.NoteTransition");

    @Test
    void resolvesTheEffectiveOverrideOfAnInheritedConcreteHost() {
        TypedProcessors.Resolving.reset();
        TypedProcessors.Resolving.method(CONCRETE_PUBLISH, Bindings.Role.ACTION, TypedProcessors.DOCS);

        Compilation.Result result = resolve(hosts());

        assertTrue(result.success(), result.describe());
        assertEquals("fx.ConcreteActions#fx.ConcreteActions.publish"
                        + "(io.github.graphmaquina.api.TransitionContext<fx.Doc,fx.DocStatus,fx.DocTransition>)",
                TypedProcessors.Resolving.resolved(CONCRETE_PUBLISH, Bindings.Role.ACTION)
                        .orElseThrow(() -> new AssertionError(result.describe())));
        assertEquals("host.publish(context)",
                TypedProcessors.Resolving.emitted(CONCRETE_PUBLISH, Bindings.Role.ACTION)
                        .orElseThrow(() -> new AssertionError(result.describe())));
    }

    @Test
    void writesTheParameterTypeThatKeepsTheSelectedOverloadAndNothingMore() {
        TypedProcessors.Resolving.reset();
        TypedProcessors.Resolving.method(CONDITIONS_READY, Bindings.Role.CONDITION, TypedProcessors.DOCS,
                TypedProcessors.PAGES);
        Map<TypeName, String> sources = competing();

        Compilation.Result result = resolve(sources);

        assertTrue(result.success(), result.describe());
        String call = TypedProcessors.Resolving.emitted(CONDITIONS_READY, Bindings.Role.CONDITION)
                .orElseThrow(() -> new AssertionError(result.describe()));
        assertEquals("host.ready(entity, (java.lang.Iterable<? extends fx.Page>) peers, view)", call);

        Map<TypeName, String> bound = new LinkedHashMap<>(sources);
        bound.put(new TypeName("fx.Bound"), """
                package fx;
                import io.github.graphmaquina.api.WatchCondition;
                public final class Bound {
                    public static WatchCondition<Doc, Page, PageStatus, PageTransition> of(Conditions host) {
                        return (entity, peers, view) -> %s;
                    }
                }
                """.formatted(call));
        Compilation.Result compiled = Compilation.compileTyped(bound);

        assertTrue(compiled.success(), compiled.describe());
    }

    @Test
    void picksTheOverloadOfTheRequestedRoleAndKeepsAStaticOneOffTheBuilder() {
        TypedProcessors.Resolving.reset();
        TypedProcessors.Resolving.method(OVERLOADS_RUN, Bindings.Role.ACTION, TypedProcessors.DOCS);
        TypedProcessors.Resolving.method(OVERLOADS_RUN, Bindings.Role.GUARD, TypedProcessors.DOCS);
        TypedProcessors.Resolving.method(OVERLOADS_READY, Bindings.Role.GUARD, TypedProcessors.DOCS);

        Compilation.Result result = resolve(hosts());

        assertTrue(result.success(), result.describe());
        assertEquals("fx.Overloads#fx.Overloads.run"
                        + "(io.github.graphmaquina.api.TransitionContext<fx.Doc,fx.DocStatus,fx.DocTransition>)",
                TypedProcessors.Resolving.resolved(OVERLOADS_RUN, Bindings.Role.ACTION)
                        .orElseThrow(() -> new AssertionError(result.describe())));
        assertEquals("fx.Overloads#fx.Overloads.run"
                        + "(io.github.graphmaquina.api.GuardContext<fx.Doc,fx.DocStatus,fx.DocTransition>)",
                TypedProcessors.Resolving.resolved(OVERLOADS_RUN, Bindings.Role.GUARD)
                        .orElseThrow(() -> new AssertionError(result.describe())));
        assertEquals("fx.Overloads#fx.Overloads.ready"
                        + "(io.github.graphmaquina.api.GuardContext<fx.Doc,fx.DocStatus,fx.DocTransition>) static",
                TypedProcessors.Resolving.resolved(OVERLOADS_READY, Bindings.Role.GUARD)
                        .orElseThrow(() -> new AssertionError(result.describe())));
    }

    @Test
    void refusesASymbolThisCompilationDoesNotExport() {
        Map<TypeName, String> sources = hosts();
        sources.put(FAKE, """
                package fx;
                import io.github.graphmaquina.annotation.internal.GeneratedSymbol;
                import io.github.graphmaquina.annotation.internal.SymbolKind;
                import io.github.graphmaquina.symbol.ActionSymbol;
                @GeneratedSymbol(host = Overloads.class, member = "run", kinds = SymbolKind.ACTION)
                public final class Fake implements ActionSymbol { }
                """);
        TypedProcessors.Resolving.reset();
        TypedProcessors.Resolving.method(FAKE, Bindings.Role.ACTION, TypedProcessors.DOCS);

        Compilation.Result result = resolve(sources);

        assertFalse(result.success(), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG605), result::describe);
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("[" + DiagnosticCode.SG605 + "]")
                && error.contains("fx.Fake")), result::describe);
    }

    /**
     * A host without {@code @GraphBindings} exports only the hook it marks itself, so its symbol does not reach the
     * marked hook of the same name and arity that it inherits: that one is an overload, not an override, of the
     * exported hook.
     */
    @Test
    void refusesAnInheritedOverloadThatTheSymbolDoesNotExport() {
        Compilation.Result result = Compilation.compileTyped(inheritedOverload());

        assertEquals(List.of("[" + DiagnosticCode.SG505
                + "] no exported hook named notified on fx.Payments has the signature this machine"
                + " needs; expected void notified(Doc) or void notified(Doc, CommitContext<DocStatus, DocTransition>)"),
                result.errors(), result.describe());
    }

    @Test
    void refusesACandidateThatDoesNotFitTheEntityOfTheMachineUsingIt() {
        TypedProcessors.Resolving.reset();
        TypedProcessors.Resolving.method(OVERLOADS_RUN, Bindings.Role.ACTION,
                new TypedProcessors.MachineNames(NOTE, NOTE_STATUS, NOTE_TRANSITION));

        Compilation.Result result = resolve(hosts());

        assertFalse(result.success(), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG505), result::describe);
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("[" + DiagnosticCode.SG505 + "]")
                && error.contains("TransitionContext<Note, NoteStatus, NoteTransition>")), result::describe);
    }

    /**
     * A raw {@code CompletionStage} is no {@code CompletionStage<ActionOutcome>} nor
     * {@code CompletionStage<GuardResult>}, which only an unchecked conversion would make it, so an action or a guard
     * returning one fits no machine, and the refusal names the results that would.
     */
    @Test
    void refusesARawCompletionStageAsTheResultOfAnActionOrAGuard() {
        Map<TypeName, String> sources = hosts();
        sources.put(new TypeName("fx.Stages"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.annotation.GraphGuard;
                import io.github.graphmaquina.api.GuardContext;
                import io.github.graphmaquina.api.TransitionContext;
                import java.util.concurrent.CompletionStage;
                @SuppressWarnings("rawtypes")
                public final class Stages {
                    @GraphAction
                    public CompletionStage publish(TransitionContext<Doc, DocStatus, DocTransition> context) {
                        return null;
                    }
                    @GraphGuard public CompletionStage approved(GuardContext<Doc, DocStatus, DocTransition> context) {
                        return null;
                    }
                }
                """);
        TypedProcessors.Resolving.reset();
        TypedProcessors.Resolving.method(new TypeName("fx.StagesRefs.Publish"), Bindings.Role.ACTION,
                TypedProcessors.DOCS);
        TypedProcessors.Resolving.method(new TypeName("fx.StagesRefs.Approved"), Bindings.Role.GUARD,
                TypedProcessors.DOCS);

        Compilation.Result result = resolve(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG505
                + "] no exported action named publish on fx.Stages has the signature this machine"
                        + " needs; expected ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition>) or"
                        + " CompletionStage<ActionOutcome> publish(TransitionContext<Doc, DocStatus, DocTransition>)",
                "[" + DiagnosticCode.SG505
                        + "] no exported guard named approved on fx.Stages has the signature this machine needs;"
                        + " expected GuardResult approved(GuardContext<Doc, DocStatus, DocTransition>) or"
                        + " CompletionStage<GuardResult> approved(GuardContext<Doc, DocStatus, DocTransition>)"),
                result.errors(), result.describe());
    }

    /** An entity, a peer, and a marked condition an unmarked overload of the same arity competes with. */
    private static Map<TypeName, String> competing() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(FxTypes.DOC_STATUS, """
                package fx;
                public enum DocStatus { DRAFT, PUBLISHED }
                """);
        sources.put(FxTypes.DOC_TRANSITION, """
                package fx;
                public enum DocTransition { PUBLISH }
                """);
        sources.put(FxTypes.DOC, """
                package fx;
                public final class Doc { }
                """);
        sources.put(FxTypes.PAGE_STATUS, """
                package fx;
                public enum PageStatus { OPEN, DONE }
                """);
        sources.put(FxTypes.PAGE_TRANSITION, """
                package fx;
                public enum PageTransition { FINISH }
                """);
        sources.put(FxTypes.PAGE, """
                package fx;
                public final class Page { }
                """);
        sources.put(new TypeName("fx.Conditions"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphCondition;
                import io.github.graphmaquina.api.PeerView;
                import java.util.Collection;
                public final class Conditions {
                    @GraphCondition
                    public boolean ready(Doc doc, Iterable<? extends Page> pages, \
                PeerView<Page, PageStatus, PageTransition> view) {
                        return true;
                    }
                    public boolean ready(Doc doc, Collection<? extends Page> pages, \
                PeerView<Page, PageStatus, PageTransition> view) {
                        return false;
                    }
                }
                """);
        return sources;
    }

    /**
     * A machine that calls {@code PaymentsRefs.Notified} after commit, and its host {@code fx.Payments}, which carries
     * no {@code @GraphBindings}, marks a hook {@code notified(Other)} and inherits the marked hook
     * {@code notified(Doc)} of {@code fx.BaseHooks}.
     */
    private static Map<TypeName, String> inheritedOverload() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(FxTypes.DOC_STATUS, "package fx;\npublic enum DocStatus { DRAFT, PUBLISHED }\n");
        sources.put(FxTypes.DOC_TRANSITION, "package fx;\npublic enum DocTransition { PUBLISH }\n");
        sources.put(FxTypes.DOC, """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class Doc {
                    @GraphProperty private DocStatus status = DocStatus.DRAFT;
                    @GraphProperty public String id() { return "doc"; }
                    public DocStatus status() { return status; }
                    public void status(DocStatus value) { status = value; }
                }
                """);
        sources.put(new TypeName("fx.Other"), "package fx;\npublic final class Other { }\n");
        sources.put(FxTypes.BASE_HOOKS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphHook;
                public class BaseHooks {
                    @GraphHook public void notified(Doc doc) { }
                }
                """);
        sources.put(new TypeName("fx.Payments"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphHook;
                public class Payments extends BaseHooks {
                    @GraphHook public void notified(Other other) { }
                }
                """);
        sources.put(FxTypes.DOCS, """
                package fx;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import static fx.DocStatus.*;
                import static fx.DocTransition.*;
                @GenerateGraphApi
                @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED,
                    state = DocRefs.Status.class, id = DocRefs.Id.class)
                @DocsGraph.StatePolicy(state = DRAFT, otherwise = "publish before finishing")
                public interface Docs extends Machine<Doc, DocStatus, DocTransition> {
                    @DocsGraph.Transition(id = PUBLISH, from = DRAFT, to = PUBLISHED,
                        afterCommit = PaymentsRefs.Notified.class)
                    Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
                }
                """);
        return sources;
    }

    /** Prepares the fixture and compiles it with the resolving processor instead of the real one. */
    private static Compilation.Result resolve(Map<TypeName, String> sources) {
        return Compilation.compileWithoutLifecycle(Compilation.prepare(sources),
                List.of("-processor", TypedProcessors.Resolving.class.getName()));
    }

    /** The two entities of {@link #hosts()}, each with its states and its transitions. */
    private static void putEntities(Map<TypeName, String> sources) {
        sources.put(FxTypes.DOC_STATUS, """
                package fx;
                public enum DocStatus { DRAFT, PUBLISHED }
                """);
        sources.put(FxTypes.DOC_TRANSITION, """
                package fx;
                public enum DocTransition { PUBLISH }
                """);
        sources.put(FxTypes.DOC, """
                package fx;
                public final class Doc { }
                """);
        sources.put(NOTE_STATUS, """
                package fx;
                public enum NoteStatus { OPEN, CLOSED }
                """);
        sources.put(NOTE_TRANSITION, """
                package fx;
                public enum NoteTransition { FILE }
                """);
        sources.put(NOTE, """
                package fx;
                public final class Note { }
                """);
    }

    /** Two entities with their states, a marked generic base with a concrete host, and an overload family. */
    private static Map<TypeName, String> hosts() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putEntities(sources);
        sources.put(FxTypes.BASE_ACTIONS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                public class BaseActions<E, S extends Enum<S>, T extends Enum<T>> {
                    @GraphAction public ActionOutcome publish(TransitionContext<E, S, T> context) {
                        return ActionOutcome.ok();
                    }
                }
                """);
        sources.put(new TypeName("fx.ConcreteActions"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphBindings;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                @GraphBindings
                public final class ConcreteActions extends BaseActions<Doc, DocStatus, DocTransition> {
                    @Override public ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> context) {
                        return ActionOutcome.ok();
                    }
                }
                """);
        sources.put(new TypeName("fx.Overloads"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.annotation.GraphGuard;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.GuardContext;
                import io.github.graphmaquina.api.GuardResult;
                import io.github.graphmaquina.api.TransitionContext;
                public final class Overloads {
                    @GraphAction public ActionOutcome run(TransitionContext<Doc, DocStatus, DocTransition> context) {
                        return ActionOutcome.ok();
                    }
                    @GraphGuard public GuardResult run(GuardContext<Doc, DocStatus, DocTransition> context) {
                        return GuardResult.pass();
                    }
                    @GraphGuard public static GuardResult ready(GuardContext<Doc, DocStatus, DocTransition> context) {
                        return GuardResult.pass();
                    }
                }
                """);
        return sources;
    }
}
