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
 * An exported member is a published contract, so it is checked against javac's own declarations whether or not
 * a graph of this compilation uses it. Most of these fixtures declare no machine: what fails is the export
 * itself. The last two declare machines, to show what a failing export leaves of the rest of the compilation.
 */
class ExportValidationTest {

    /** What a property has to be, in the words of its refusal. */
    private static final String INSTANCE_METHOD = "public instance method";

    /** The hook of several fixtures, as a refusal names it. */
    private static final String NOTIFIED = "notified";

    /** What a refusal says of a method and the one whose contract it contradicts. */
    private static final String OVERRIDES = "overrides";

    @Test
    void refusesAMarkedMethodTheGeneratedCodeCouldNotCall() {
        Compilation.Result result = Compilation.compileTyped(exports(new TypeName("fx.Hidden"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;
                public final class Hidden {
                    @GraphAction private ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> \
                context) {
                        return ActionOutcome.ok();
                    }
                }
                """));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG604, "publish", "public"), result::describe);
    }

    @Test
    void refusesAnActionThatDoesNotReturnAnOutcome() {
        Compilation.Result result = Compilation.compileTyped(exports(new TypeName("fx.Wrong"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.TransitionContext;
                public final class Wrong {
                    @GraphAction public String publish(TransitionContext<Doc, DocStatus, DocTransition> context) {
                        return "no";
                    }
                }
                """));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG604, "publish", "ActionOutcome"), result::describe);
    }

    @Test
    void refusesAGuardThatDecidesNothing() {
        Compilation.Result result = Compilation.compileTyped(exports(new TypeName("fx.Voids"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphGuard;
                import io.github.graphmaquina.api.GuardContext;
                public final class Voids {
                    @GraphGuard public void approved(GuardContext<Doc, DocStatus, DocTransition> context) { }
                }
                """));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG604, "approved", "GuardResult"), result::describe);
    }

    /**
     * A raw {@code CompletionStage} is no {@code CompletionStage<ActionOutcome>} nor
     * {@code CompletionStage<GuardResult>}: only an unchecked conversion would make it one, and the companion could not
     * pass it on without one. Both an action and a guard that return it are refused where they are declared.
     */
    @Test
    void refusesAnActionAndAGuardThatReturnARawCompletionStage() {
        Compilation.Result result = Compilation.compileTyped(exports(new TypeName("fx.Raw"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.annotation.GraphGuard;
                import io.github.graphmaquina.api.GuardContext;
                import io.github.graphmaquina.api.TransitionContext;
                import java.util.concurrent.CompletionStage;
                @SuppressWarnings("rawtypes")
                public final class Raw {
                    @GraphAction
                    public CompletionStage publish(TransitionContext<Doc, DocStatus, DocTransition> context) {
                        return null;
                    }
                    @GraphGuard public CompletionStage approved(GuardContext<Doc, DocStatus, DocTransition> context) {
                        return null;
                    }
                }
                """));

        assertEquals(List.of("[" + DiagnosticCode.SG604
                + "] fx.Raw.approved does not have the signature of a guard: expected GuardResult"
                        + " or CompletionStage<GuardResult> from one GuardContext",
                "[" + DiagnosticCode.SG604
                        + "] fx.Raw.publish does not have the signature of an action: expected ActionOutcome"
                        + " or CompletionStage<ActionOutcome> from one TransitionContext"),
                result.errors(), result.describe());
    }

    @Test
    void refusesAHookThatDoesNotTakeTheEntityAlone() {
        Compilation.Result result = Compilation.compileTyped(exports(FxTypes.HOOKS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphHook;
                public final class Hooks {
                    @GraphHook public String notified(Doc doc, String note) { return note; }
                }
                """));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG604, NOTIFIED), result::describe);
    }

    @Test
    void refusesAnOverrideThatContradictsTheRoleOfItsContract() {
        Compilation.Result result = Compilation.compileTyped(exports(FxTypes.BASE_HOOKS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphHook;
                public class BaseHooks {
                    @GraphHook public void notified(Doc doc) { }
                }
                """, FxTypes.SUB_HOOKS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphGuard;
                public final class SubHooks extends BaseHooks {
                    @Override @GraphGuard public void notified(Doc doc) { }
                }
                """));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG604, NOTIFIED, OVERRIDES), result::describe);
    }

    /**
     * The contract of an override that contradicts its role is a supertype of the overriding class along three paths:
     * through the superclass that implements it, and through two interfaces that extend it. It is reported once.
     */
    @Test
    void reportsAContractReachedAlongSeveralPathsOnce() {
        Map<TypeName, String> sources = exports(FxTypes.NOTIFYING, """
                package fx;
                import io.github.graphmaquina.annotation.GraphHook;
                public interface Notifying {
                    @GraphHook default void notified(Doc doc) { }
                }
                """, FxTypes.SUB_HOOKS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphGuard;
                public final class SubHooks extends BaseHooks implements Left, Right {
                    @Override @GraphGuard public void notified(Doc doc) { }
                }
                """);
        sources.put(FxTypes.BASE_HOOKS, "package fx;\npublic class BaseHooks implements Notifying { }\n");
        sources.put(FxTypes.LEFT, "package fx;\npublic interface Left extends Notifying { }\n");
        sources.put(FxTypes.RIGHT, "package fx;\npublic interface Right extends Notifying { }\n");

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG604
                + "] fx.SubHooks.notified is exported as a guard, but it overrides"
                + " fx.Notifying.notified, whose contract is a hook"), result.errors().stream()
                .filter((String error) -> error.contains(OVERRIDES)).toList(), result.describe());
    }

    @Test
    void acceptsAWellFormedGenericBaseWithoutAConcreteEntity() {
        Compilation.Result result = Compilation.compileTyped(exports(FxTypes.BASE_ACTIONS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.annotation.GraphGuard;
                import io.github.graphmaquina.annotation.GraphHook;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.GuardContext;
                import io.github.graphmaquina.api.GuardResult;
                import io.github.graphmaquina.api.TransitionContext;
                public class BaseActions<E, S extends Enum<S>, T extends Enum<T>> {
                    @GraphAction public ActionOutcome publish(TransitionContext<E, S, T> context) {
                        return ActionOutcome.ok();
                    }
                    @GraphGuard public GuardResult approved(GuardContext<E, S, T> context) {
                        return GuardResult.pass();
                    }
                    @GraphHook public void notified(E entity) { }
                }
                """));

        assertTrue(result.success(), result.describe());
        assertEquals(0, result.countError(DiagnosticCode.SG604), result::describe);
    }

    @Test
    void refusesAMarkedGetterTheGeneratedCodeCouldNotCall() {
        Compilation.Result result = Compilation.compileTyped(exports(new TypeName("fx.Shut"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class Shut {
                    @GraphProperty private DocStatus status() { return DocStatus.DRAFT; }
                }
                """));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG604, "status", INSTANCE_METHOD), result::describe);
    }

    @Test
    void refusesAMarkedGetterThatIsNotReadFromAnEntityAtAll() {
        Compilation.Result result = Compilation.compileTyped(exports(new TypeName("fx.Shared"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class Shared {
                    @GraphProperty public static String id() { return "shared"; }
                }
                """));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG604, "id", INSTANCE_METHOD), result::describe);
    }

    @Test
    void refusesAnExportWhoseMarkerDisappearedAfterItWasGenerated() {
        Compilation.Prepared prepared = Compilation.prepare(exports(FxTypes.HOST, ACTION_HOST));
        ManifestEdits.original(prepared, FxTypes.HOST,
                (String host) -> host.replace("@GraphAction ", ""));

        Compilation.Result result = Compilation.compilePrepared(prepared);

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG604, "no longer declares as a graph member"), result::describe);
    }

    @Test
    void refusesAnExportWhoseRoleChangedAfterItWasGenerated() {
        Compilation.Prepared prepared = Compilation.prepare(exports(FxTypes.HOST, ACTION_HOST));
        ManifestEdits.original(prepared, FxTypes.HOST, (String host) -> host.replace("@GraphAction", "@GraphGuard")
                .replace("import io.github.graphmaquina.annotation.GraphAction;",
                        "import io.github.graphmaquina.annotation.GraphGuard;"));

        Compilation.Result result = Compilation.compilePrepared(prepared);

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG604, "as an action, which it no longer declares"),
                result::describe);
    }

    /**
     * An export that does not hold stops what is generated, not what is checked: a machine that does not use it is
     * still validated, so its own problems are reported in the same build. Nothing else is generated either: neither
     * the companion of Pages, a valid machine that does not use the export, nor that of Shelf, a valid set that holds
     * Pages alone, although nothing else is wrong with them.
     */
    @Test
    void reportsTheOtherProblemsOfTheCompilationBesideAnExportThatDoesNotHold() {
        Map<TypeName, String> sources = Fixtures.withPages(Fixtures.DOCS_HEADER_WITH_A_BLANK_REASON,
                Fixtures.DOCS_BODY);
        sources.put(new TypeName("fx.Audit"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.TransitionContext;
                public final class Audit {
                    @GraphAction public String record(TransitionContext<Doc, DocStatus, DocTransition> context) {
                        return "recorded";
                    }
                }
                """);
        sources.put(FxTypes.SHELF, """
                package fx;
                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;
                @StateGraphs
                public interface Shelf extends Machines {
                    Pages pages();
                }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(1, result.countError(DiagnosticCode.SG604), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG103), result.describe());
        assertEquals(2, result.errors().size(), result.describe());
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
        assertFalse(result.hasGenerated(FxTypes.PAGES_RUNTIME), result.describe());
        assertFalse(result.hasGenerated(FxTypes.SHELF_RUNTIME), result.describe());
    }

    /**
     * A machine that uses the export which does not hold is not reported again where it uses it: the export's own
     * SG604 already says what is wrong. Every other machine is validated all the same.
     */
    @Test
    void doesNotRepeatAnExportThatDoesNotHoldAtItsUseButValidatesTheOtherMachines() {
        Map<TypeName, String> sources = Fixtures.withPages(Fixtures.DOCS_HEADER, Fixtures.DOCS_BODY);
        sources.put(FxTypes.DOC_ACTIONS, sources.get(FxTypes.DOC_ACTIONS).replace(
                "@GraphAction public ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> ctx) "
                        + "{ calls.add(\"publish\"); return ActionOutcome.ok(); }",
                "@GraphAction public String publish(TransitionContext<Doc, DocStatus, DocTransition> ctx) "
                        + "{ return \"publish\"; }"));
        sources.put(FxTypes.PAGES, Fixtures.PAGES_WITH_A_BLANK_REASON);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(1, result.countError(DiagnosticCode.SG604), result.describe());
        assertEquals(0, result.countError(DiagnosticCode.SG505), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG103), result.describe());
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
        assertFalse(result.hasGenerated(FxTypes.PAGES_RUNTIME), result.describe());
    }

    /** A well-formed action host, so that only what a test changes about it can make its export invalid. */
    private static final String ACTION_HOST = """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            import io.github.graphmaquina.api.ActionOutcome;
            import io.github.graphmaquina.api.TransitionContext;
            public final class Host {
                @GraphAction public ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> context) {
                    return ActionOutcome.ok();
                }
            }
            """;

    /** The entity and its state and transition enums, which every fixture needs, plus the host under test. */
    private static Map<TypeName, String> exports(TypeName type, String source) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(FxTypes.DOC_STATUS, Fixtures.TWO_DOC_STATES);
        sources.put(FxTypes.DOC_TRANSITION, Fixtures.ONE_DOC_TRANSITION);
        sources.put(FxTypes.DOC, Fixtures.BARE_DOC);
        sources.put(type, source);
        return sources;
    }

    /** The same, for a contract and the subtype that overrides it. */
    private static Map<TypeName, String> exports(TypeName type, String source, TypeName other,
            String otherSource) {
        Map<TypeName, String> sources = exports(type, source);
        sources.put(other, otherSource);
        return sources;
    }
}
