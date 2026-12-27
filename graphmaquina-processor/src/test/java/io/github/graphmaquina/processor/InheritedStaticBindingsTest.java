package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * A host marked {@code @GraphBindings} exports the marked static methods it inherits, and the companion calls a
 * static binding through that host, so the method the call reaches is the method the symbol exports. A static method
 * the host does not inherit is not exported through it: one an unmarked method of the host hides, whose symbol is
 * then javac's to refuse as any unknown name is, and one of an interface, which only the interface's own symbol
 * exports. A marked method that hides another is the one exported and called. A hidden method the generator cannot
 * tell is hidden, because its parameter is a type variable whose bound only javac knows, is refused as an export
 * that does not hold.
 */
class InheritedStaticBindingsTest {

    /** The base whose marked static action records that it ran. */
    private static final String BASE = """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            import io.github.graphmaquina.api.ActionOutcome;
            import io.github.graphmaquina.api.TransitionContext;
            public class BaseActions {
                public static String ran = "none";
                @GraphAction public static ActionOutcome archive(TransitionContext<Doc, DocStatus, DocTransition> \
            context) {
                    ran = "BaseActions.archive";
                    return ActionOutcome.ok();
                }
            }
            """;

    /** The host, which hides the base's action with one of its own, whose marker {@link #host} writes. */
    private static final String HOST = """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            import io.github.graphmaquina.annotation.GraphBindings;
            import io.github.graphmaquina.api.ActionOutcome;
            import io.github.graphmaquina.api.TransitionContext;
            @GraphBindings public final class Host extends BaseActions {
                %s public static ActionOutcome archive(TransitionContext<Doc, DocStatus, DocTransition> context) {
                    ran = "Host.archive";
                    return ActionOutcome.ok();
                }
                @GraphAction public static ActionOutcome keep(TransitionContext<Doc, DocStatus, DocTransition> \
            context) {
                    return ActionOutcome.ok();
                }
            }
            """;

    /** Publishes a document through the companion and answers which action ran. */
    private static final String SCENARIO = """
            package fx;
            import io.github.graphmaquina.runtime.StateMachines;
            public final class Scenario {
                private Scenario() { }
                public static String run() {
                    Docs docs = new DocsRuntime(StateMachines.from(DocsRuntime.graph())
                            .state((Doc doc) -> doc.status(), \
            (Doc doc, DocStatus status) -> doc.status(status)).build());
                    docs.publish(new Doc());
                    return BaseActions.ran;
                }
            }
            """;

    /** What the one edge of the machine binds. */
    @RequiredArgsConstructor
    private enum Edge {

        ARCHIVE_OF_HOST("action = HostRefs.Archive.class"),
        PUBLISH_OF_DOC_ACTIONS("action = DocActionsRefs.Publish.class"),

        /** The base's action, and the hook the interface declares, named through the host that implements it. */
        HOOK_THROUGH_HOST("action = BaseActionsRefs.Archive.class, afterCommit = HostRefs.Announced.class"),

        /** The same action and hook, the hook named through the interface itself. */
        HOOK_THROUGH_INTERFACE("action = BaseActionsRefs.Archive.class, afterCommit = HooksRefs.Announced.class");

        private final String elements;
    }

    @Test
    void callsTheMarkedStaticMethodThatHidesAnother() throws Exception {
        Map<TypeName, String> sources = machine(Edge.ARCHIVE_OF_HOST);
        sources.put(FxTypes.BASE_ACTIONS, BASE);
        sources.put(FxTypes.HOST, host(true));
        sources.put(FxTypes.SCENARIO, SCENARIO);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
        assertEquals("Host.archive", result.run(FxTypes.SCENARIO));
    }

    @Test
    void doesNotExportAStaticMethodTheHostHidesWithAnUnmarkedOne() {
        Map<TypeName, String> sources = machine(Edge.ARCHIVE_OF_HOST);
        sources.put(FxTypes.BASE_ACTIONS, BASE);
        sources.put(FxTypes.HOST, host(false));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertFalse(result.success(), result.describe());
        assertEquals(List.of(), sgErrors(result), result.describe());
        assertTrue(result.errors().stream().anyMatch((String error) -> error.contains(Compilation.CANNOT_FIND_SYMBOL)
                && error.contains("class Archive")), result.describe());
    }

    @Test
    void exportsAStaticMethodOfAnInterfaceOnlyThroughTheInterface() throws Exception {
        Map<TypeName, String> hooks = Map.of(FxTypes.HOOKS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphHook;
                public interface Hooks {
                    @GraphHook static void announced(Doc doc) {
                        BaseActions.ran = "Hooks.announced";
                    }
                }
                """);
        String host = """
                package fx;
                import io.github.graphmaquina.annotation.GraphBindings;
                @GraphBindings public final class Host extends BaseActions implements Hooks { }
                """;
        Map<TypeName, String> throughHost = machine(Edge.HOOK_THROUGH_HOST);
        throughHost.putAll(hooks);
        throughHost.put(FxTypes.BASE_ACTIONS, BASE);
        throughHost.put(FxTypes.HOST, host);
        Map<TypeName, String> throughInterface = machine(Edge.HOOK_THROUGH_INTERFACE);
        throughInterface.putAll(hooks);
        throughInterface.put(FxTypes.BASE_ACTIONS, BASE);
        throughInterface.put(FxTypes.HOST, host);
        throughInterface.put(FxTypes.SCENARIO, SCENARIO);

        Compilation.Result refused = Compilation.compileTyped(throughHost);
        Compilation.Result accepted = Compilation.compileTyped(throughInterface);

        assertFalse(refused.success(), refused.describe());
        assertEquals(List.of(), sgErrors(refused), refused.describe());
        assertTrue(refused.errors().stream().anyMatch((String error) -> error.contains(Compilation.CANNOT_FIND_SYMBOL)
                && error.contains("class Announced")), refused.describe());
        assertTrue(accepted.success(), accepted.describe());
        assertEquals("Hooks.announced", accepted.run(FxTypes.SCENARIO));
    }

    @Test
    void refusesAHiddenStaticMethodWhoseParameterIsATypeVariable() {
        Map<TypeName, String> sources = machine(Edge.PUBLISH_OF_DOC_ACTIONS);
        sources.put(FxTypes.BASE_ACTIONS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                public class BaseActions {
                    @GraphAction
                    public static <C extends TransitionContext<Doc, DocStatus, DocTransition>> ActionOutcome \
                archive(C context) {
                        return ActionOutcome.ok();
                    }
                }
                """);
        sources.put(FxTypes.HOST, """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.annotation.GraphBindings;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                @GraphBindings public final class Host extends BaseActions {
                    public static <X extends TransitionContext<Doc, DocStatus, DocTransition>> ActionOutcome \
                archive(X context) {
                        return ActionOutcome.ok();
                    }
                    @GraphAction public static ActionOutcome keep(TransitionContext<Doc, DocStatus, DocTransition> \
                context) {
                        return ActionOutcome.ok();
                    }
                }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertFalse(result.success(), result.describe());
        assertEquals(List.of("[" + DiagnosticCode.SG604
                + "] fx.HostRefs.Archive exports fx.BaseActions.archive through fx.Host, which"
                + " does not inherit it: fx.Host.archive hides it"), sgErrors(result), result.describe());
    }

    /** The smallest machine, whose one edge binds what {@code edge} does. */
    private static Map<TypeName, String> machine(Edge edge) {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace("action = DocActionsRefs.Publish.class",
                edge.elements));
        return sources;
    }

    /** The host whose own {@code archive} is a marked action if {@code marked}, and else a plain method. */
    private static String host(boolean marked) {
        return HOST.formatted(marked ? "@GraphAction" : "");
    }

    /** The errors of {@code result} that carry an SG code. */
    private static List<String> sgErrors(Compilation.Result result) {
        return result.errors().stream().filter((String error) -> error.startsWith("[SG")).toList();
    }
}
