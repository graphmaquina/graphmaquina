package io.github.graphmaquina.processor;

import static io.github.graphmaquina.processor.FixtureSources.replaced;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * An after-commit hook takes the entity alone or the entity and a {@code CommitContext}. The companion registers
 * the first with {@code afterCommit} and the second with {@code afterCommitWith}, and the second receives the
 * origin, the destination, the kind and the terminality of each committed transition. A second parameter that is no
 * {@code CommitContext}, a result that is not void and extra parameters are refused as {@code SG604} where the hook
 * is exported; a context of other enums, a raw or wildcard one and two marked declarations that both fit are
 * refused as {@code SG505} where it is bound.
 */
class CommitHookTest {

    private static final TypeName PROBE_NAME = new TypeName("fx.Probe");

    /** The body of a hook that records the name of the state each transition enters. */
    private static final String RECORDS_THE_DESTINATION = "calls.add(context.to().name());";

    /** What {@link #PROBE} answers when that hook heard both transitions. */
    private static final String BOTH_DESTINATIONS = "[REVIEW, PUBLISHED]";

    /** The parameters the hook of a fixture declares. */
    @RequiredArgsConstructor
    private enum HookParameters {

        ENTITY(FacadeTexts.Parameters.ENTITY.toString()),
        CONTEXT("Doc doc, CommitContext<DocStatus, DocTransition> context"),
        CONTEXT_AND_ANOTHER("Doc doc, CommitContext<DocStatus, DocTransition> context, String extra"),
        CONTEXT_OF_ANOTHER_ENUM("Doc doc, CommitContext<OtherStatus, DocTransition> context"),
        RAW_CONTEXT("Doc doc, CommitContext context"),
        WILDCARD_CONTEXT("Doc doc, CommitContext<?, ?> context"),
        NO_CONTEXT("Doc doc, String context");

        private final String source;
    }

    /** Runs the machine through SUBMIT and PUBLISH and answers the calls the hook recorded. */
    private static final String PROBE = """
            package fx;
            import io.github.graphmaquina.api.StateMachine;
            import io.github.graphmaquina.runtime.StateMachines;
            import java.time.Duration;
            public final class Probe {
                public static String run() {
                    DocActions actions = new DocActions();
                    StateMachine<Doc, DocStatus, DocTransition> machine = StateMachines.from(DocsRuntime.graph(actions))
                            .state(Doc::status, Doc::status).asyncTimeout(Duration.ofSeconds(5)).build();
                    Doc doc = new Doc();
                    machine.execute(doc, DocTransition.SUBMIT);
                    machine.execute(doc, DocTransition.PUBLISH);
                    return actions.calls.toString();
                }
            }
            """;

    @Test
    void generatedHooksReceiveEachCommittedTransitionAndItsGraphTerminality() throws Exception {
        Compilation.Result result = Compilation.compileTyped(fixture(HookParameters.CONTEXT, """
                calls.add(context.from() + ":" + context.to() + ":" + context.kind()
                        + ":" + context.isTerminal() + ":" + doc.status());
                """));

        assertTrue(result.success(), result.describe());
        assertEquals("[DRAFT:REVIEW:MOVE:false:REVIEW, REVIEW:PUBLISHED:ACTION:true:PUBLISHED]",
                result.run(PROBE_NAME));
    }

    @Test
    void preservesTheEntityOnlySignature() throws Exception {
        Compilation.Result result = Compilation.compileTyped(
                fixture(HookParameters.ENTITY, "calls.add(doc.status().toString());"));
        assertTrue(result.success(), result.describe());
        String runtime = result.generated(FxTypes.DOCS_RUNTIME);
        assertTrue(runtime.contains(".afterCommit(new HookName(\"notified\"), (doc) -> docActions.notified(doc))"),
                runtime);
        assertEquals(BOTH_DESTINATIONS, result.run(PROBE_NAME));
    }

    @Test
    void deliversTheContextAfterAnAsynchronousActionCommits() throws Exception {
        Map<TypeName, String> sources = fixture(HookParameters.CONTEXT,
                "calls.add(context.to() + \":\" + context.kind() + \":\" + context.isTerminal());");
        sources.put(FxTypes.DOC_ACTIONS, replaced(sources.get(FxTypes.DOC_ACTIONS),
                "public ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> context) {"
                        + " return ActionOutcome.ok(); }",
                "public java.util.concurrent.CompletionStage<ActionOutcome> publish("
                        + "TransitionContext<Doc, DocStatus, DocTransition> context) {"
                        + " return java.util.concurrent.CompletableFuture.completedFuture(ActionOutcome.ok()); }"));
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result.describe());
        String runtime = result.generated(FxTypes.DOCS_RUNTIME);
        assertTrue(runtime.contains(".asyncAction(new ActionName(\"publish\")"), runtime);
        assertEquals("[REVIEW:MOVE:false, PUBLISHED:ACTION:true]", result.run(PROBE_NAME));
    }

    @Test
    void rejectsAnUnrelatedSecondParameterAtExport() {
        Compilation.Result result = Compilation.compileTyped(fixture(HookParameters.NO_CONTEXT, ""));
        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG604), result.describe());
    }

    @Test
    void rejectsAContextForAnotherStateEnumAtBinding() {
        Map<TypeName, String> sources = fixture(HookParameters.CONTEXT_OF_ANOTHER_ENUM, "");
        sources.put(new TypeName("fx.OtherStatus"), "package fx; public enum OtherStatus { OPEN, CLOSED }");
        Compilation.Result result = Compilation.compileTyped(sources);
        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG505), result.describe());
    }

    @Test
    void rejectsAnAmbiguousFamilyWithBothMarkedSignatures() {
        Map<TypeName, String> sources = fixture(HookParameters.CONTEXT, "");
        sources.put(FxTypes.DOC_ACTIONS, replaced(sources.get(FxTypes.DOC_ACTIONS), Fixtures.HOST_DECLARATION, """
                public final class DocActions {
                    @GraphHook public void notified(Doc doc) { }
                """));
        Compilation.Result result = Compilation.compileTyped(sources);
        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG505), result.describe());
    }

    @Test
    void resolvesAnInheritedGenericHookAgainstItsConcreteHost() throws Exception {
        Map<TypeName, String> sources = fixture(HookParameters.CONTEXT, RECORDS_THE_DESTINATION);
        String base = sources.get(FxTypes.DOC_ACTIONS);
        base = replaced(base, Fixtures.HOST_DECLARATION,
                "public class BaseActions<E, S extends Enum<S>, T extends Enum<T>> {");
        base = replaced(base, "TransitionContext<Doc, DocStatus, DocTransition>", "TransitionContext<E, S, T>");
        base = replaced(base, FacadeTexts.Parameters.ENTITY.toString(), "E doc");
        base = replaced(base, "CommitContext<DocStatus, DocTransition>", "CommitContext<S, T>");
        sources.put(FxTypes.BASE_ACTIONS, base);
        sources.put(FxTypes.DOC_ACTIONS, """
                package fx;
                @io.github.graphmaquina.annotation.GraphBindings
                public final class DocActions extends BaseActions<Doc, DocStatus, DocTransition> { }
                """);
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result.describe());
        assertEquals(BOTH_DESTINATIONS, result.run(PROBE_NAME));
    }

    @Test
    void invokesAStaticHook() throws Exception {
        Map<TypeName, String> sources = fixture(HookParameters.CONTEXT, RECORDS_THE_DESTINATION);
        String host = sources.get(FxTypes.DOC_ACTIONS);
        host = replaced(host, "public final List", "public static final List");
        host = replaced(host, "public void notified", "public static void notified");
        sources.put(FxTypes.DOC_ACTIONS, host);
        sources.put(PROBE_NAME, replaced(sources.get(PROBE_NAME), "actions.calls", "DocActions.calls"));
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result.describe());
        assertEquals(BOTH_DESTINATIONS, result.run(PROBE_NAME));
    }

    @Test
    void disambiguatesTheEntityAndContextLambdaParameterNames() throws Exception {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        fixture(HookParameters.CONTEXT, RECORDS_THE_DESTINATION)
                .forEach((TypeName name, String source) ->
                        sources.put(new TypeName(aboutCommits(name.value())), aboutCommits(source)));
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result.describe());
        String runtime = result.generated(new TypeName("fx.CommitsRuntime"));
        assertTrue(runtime.contains(".afterCommitWith(new HookName(\"notified\"), (commit, commit2) ->"
                + " commitActions.notified(commit, commit2))"), runtime);
        assertEquals(BOTH_DESTINATIONS, result.run(PROBE_NAME));
    }

    /** {@code text} with each document named a commit. */
    private static String aboutCommits(String text) {
        return text.replace("Doc", "Commit");
    }

    @Test
    void rejectsRawAndWildcardContextsAtBinding() {
        for (HookParameters parameters : List.of(HookParameters.RAW_CONTEXT, HookParameters.WILDCARD_CONTEXT)) {
            Compilation.Result result = Compilation.compileTyped(fixture(parameters, ""));
            assertFalse(result.success(), result.describe());
            assertTrue(result.hasError(DiagnosticCode.SG505), result.describe());
        }
    }

    @Test
    void rejectsNonVoidAndExtraParametersAtExport() {
        Map<TypeName, String> nonVoid = fixture(HookParameters.CONTEXT, "return true;");
        nonVoid.put(FxTypes.DOC_ACTIONS,
                replaced(nonVoid.get(FxTypes.DOC_ACTIONS), "void notified", "boolean notified"));
        Compilation.Result returned = Compilation.compileTyped(nonVoid);
        assertFalse(returned.success(), returned.describe());
        assertTrue(returned.hasError(DiagnosticCode.SG604), returned.describe());
        Compilation.Result extra = Compilation.compileTyped(fixture(HookParameters.CONTEXT_AND_ANOTHER, ""));
        assertFalse(extra.success(), extra.describe());
        assertTrue(extra.hasError(DiagnosticCode.SG604), extra.describe());
    }

    private static Map<TypeName, String> fixture(HookParameters parameters, String body) {
        Map<TypeName, String> sources = TypedFixtures.graph(new FacadeHeader("""
                @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED,
                    state = DocRefs.Status.class, id = DocRefs.Id.class)
                @DocsGraph.StatePolicy(state = DRAFT, otherwise = Refusal.SUBMIT_FIRST)
                @DocsGraph.StatePolicy(state = REVIEW, otherwise = Refusal.PUBLISH_NEXT)
                """), new FacadeMembers("""
                    @DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW, \
                afterCommit = DocActionsRefs.Notified.class)
                    Outcome<Doc, DocStatus, DocTransition> submit(Doc doc);
                    @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED, \
                action = DocActionsRefs.Publish.class,
                        afterCommit = DocActionsRefs.Notified.class)
                    Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
                """));
        sources.put(FxTypes.DOC_ACTIONS, """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.annotation.GraphHook;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.CommitContext;
                import io.github.graphmaquina.api.TransitionContext;
                import java.util.ArrayList;
                import java.util.List;
                public final class DocActions {
                    public final List<String> calls = new ArrayList<>();
                    @GraphAction public ActionOutcome publish(TransitionContext<Doc, DocStatus, DocTransition> \
                context) { return ActionOutcome.ok(); }
                    @GraphHook public void notified(%s) { %s }
                }
                """.formatted(parameters.source, body));
        sources.put(PROBE_NAME, PROBE);
        return sources;
    }
}
