package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.HookName;
import io.github.graphmaquina.processor.DefaultHookFixtures.DefaultHook;
import io.github.graphmaquina.processor.DefaultHookFixtures.EdgeElements;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Verifies how Definition's default afterCommit hook is inherited, replaced and validated for every edge. */
class DefaultAfterCommitTest {
    private static final HookName PERSIST = new HookName("persist");
    private static final HookName NOTIFIED = new HookName("notified");

    /** The edge of the fixture's header, which declares no hook of its own. */
    private static final String RETURN_EDGE = "@DocsGraph.Transition(id = RETURN, from = REVIEW, to = DRAFT)";

    private static long hooks(Compilation.Result result, HookName name) {
        return result.beforeStructure(FxTypes.DOCS_RUNTIME).lines()
            .filter(line -> line.contains(".afterCommit(\"" + name + "\""))
            .count();
    }

    @Test void omittedAndEmptyDefinitionKeepExistingBehavior() {
        for (DefaultHook value : List.of(DefaultHook.OMITTED, DefaultHook.EMPTY)) {
            Compilation.Result result = Compilation.compileTyped(DefaultHookFixtures.sources(value, EdgeElements.NONE));
            assertTrue(result.success(), result::describe);
            assertEquals(0, hooks(result, PERSIST));
            assertFalse(result.generated(FxTypes.LIBRARY_RUNTIME).contains("Recorder"));
        }
    }

    @Test void defaultReachesEveryDeclaredEdgeAndItsDependency() {
        Compilation.Result result = Compilation.compileTyped(
            DefaultHookFixtures.sources(DefaultHook.PERSIST, EdgeElements.NONE));
        assertTrue(result.success(), result::describe);
        assertEquals(3, hooks(result, PERSIST));
        assertTrue(result.generated(FxTypes.LIBRARY_RUNTIME)
            .contains("public static Builder builder(Recorder recorder, DocActions docActions)"));
        // Only a declared edge carries a hook: nothing else in the built graph may.
        assertFalse(result.generated(FxTypes.DOCS_RUNTIME).lines()
            .anyMatch(line -> line.contains(".afterCommit(") && !line.contains(".transition(")));
    }

    @Test void explicitActionReplacesDefaultAndEmptyInheritsIt() {
        Compilation.Result override = Compilation.compileTyped(
            DefaultHookFixtures.sources(DefaultHook.PERSIST, EdgeElements.NOTIFIED));
        assertTrue(override.success(), override::describe);
        assertEquals(2, hooks(override, PERSIST));
        assertEquals(1, hooks(override, NOTIFIED));
        Compilation.Result empty = Compilation.compileTyped(
            DefaultHookFixtures.sources(DefaultHook.PERSIST, EdgeElements.EMPTY_HOOK));
        assertTrue(empty.success(), empty::describe);
        assertEquals(3, hooks(empty, PERSIST));
    }

    @Test void internalActionAndMultipleFromStatesInherit() {
        Map<TypeName, String> sources = DefaultHookFixtures.sources(DefaultHook.PERSIST, EdgeElements.NONE);
        sources.compute(FxTypes.DOCS, (key, text) -> text
            .replace(RETURN_EDGE,
                "@DocsGraph.Transition(id = RETURN, from = REVIEW, to = DRAFT, action = DocActionsRefs.Publish.class)")
            .replace("@DocsGraph.Transition(id = PUBLISH, from = REVIEW,",
                "@DocsGraph.Transition(id = PUBLISH, from = {DRAFT, REVIEW},"));
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result::describe);
        assertEquals(4, hooks(result, PERSIST));
    }

    @Test void explicitMovesAndInternalEdgesReplaceDefaultWithoutUnusedInjection() {
        Map<TypeName, String> sources = DefaultHookFixtures.sources(DefaultHook.PERSIST, EdgeElements.NOTIFIED);
        sources.compute(FxTypes.DOCS, (key, text) -> text
            .replace(RETURN_EDGE,
                "@DocsGraph.Transition(id = RETURN, from = REVIEW, to = DRAFT" + EdgeElements.NOTIFIED.elements() + ")")
            .replace("@DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)",
                "@DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW" + EdgeElements.NOTIFIED.elements()
                    + ")"));
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result::describe);
        assertEquals(0, hooks(result, PERSIST));
        assertEquals(3, hooks(result, NOTIFIED));
        assertFalse(result.generated(FxTypes.LIBRARY_RUNTIME).contains("Recorder"));
        // Even an entirely overridden default must be validated at its declaration.
        sources.compute(FxTypes.RECORDER, (key, text) -> text.replace("persist(Doc doc)", "persist(String doc)"));
        Compilation.Result invalid = Compilation.compileTyped(sources);
        assertFalse(invalid.success());
        assertTrue(invalid.hasError(DiagnosticCode.SG505), invalid::describe);
        assertFalse(invalid.hasGenerated(FxTypes.DOCS_RUNTIME));
    }

    @Test void staticDefaultNeedsNoRecorderInstance() {
        Map<TypeName, String> sources = DefaultHookFixtures.sources(DefaultHook.PERSIST, EdgeElements.NONE);
        sources.compute(FxTypes.RECORDER,
            (key, text) -> text.replace("public void persist", "public static void persist"));
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result::describe);
        assertEquals(3, hooks(result, PERSIST));
        assertTrue(result.generated(FxTypes.LIBRARY_RUNTIME)
            .contains("public static Builder builder(DocActions docActions)"));
    }

    @Test void rejectsMultipleDefaultsAndAnchorsTheDeclaration() {
        Compilation.Result result = Compilation.compileTyped(DefaultHookFixtures.sources(
            DefaultHook.PERSIST_TWICE, EdgeElements.NONE));
        assertFalse(result.success());
        assertEquals(1, result.countError(DiagnosticCode.SG607), result::describe);
        assertEquals(10, result.lineOf(DiagnosticCode.SG607), result::describe);
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME));
    }

    @Test void rejectsForgedHookSymbols() {
        Map<TypeName, String> sources = DefaultHookFixtures.sources(DefaultHook.FAKE, EdgeElements.NONE);
        sources.put(new TypeName("fx.Fake"), """
            package fx;
            public final class Fake implements io.github.graphmaquina.symbol.HookSymbol { }
            """);
        Compilation.Result result = Compilation.compileTyped(sources);
        assertFalse(result.success());
        assertTrue(result.hasError(DiagnosticCode.SG605), result::describe);
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME));
    }

    @Test void rejectsAmbiguousDefaultOverloadsOnceAtTheDefinition() {
        Map<TypeName, String> sources = DefaultHookFixtures.sources(DefaultHook.PERSIST, EdgeElements.NONE);
        sources.compute(FxTypes.RECORDER, (key, text) -> text.replace(
            "@GraphHook public void persist(Doc doc) { }", """
            @GraphHook public void persist(Doc doc) { }
            @GraphHook public void persist(Doc doc, \
            io.github.graphmaquina.api.CommitContext<DocStatus, DocTransition> commit) { }
            """));
        Compilation.Result result = Compilation.compileTyped(sources);
        assertFalse(result.success());
        assertEquals(1, result.countError(DiagnosticCode.SG505), result::describe);
        assertEquals(10, result.lineOf(DiagnosticCode.SG505), result::describe);
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME));
        assertFalse(result.hasGenerated(FxTypes.LIBRARY_RUNTIME));
    }

    /**
     * An explicit self-loop is a real edge, so the transition generated for it registers exactly the one hook in
     * force on it; {@link DefaultAfterCommitRuntimeTest} runs it.
     */
    @Test void explicitSelfLoopCarriesOneEffectiveHook() {
        Map<TypeName, String> sources = DefaultHookFixtures.sources(DefaultHook.PERSIST, EdgeElements.NONE);
        sources.compute(FxTypes.DOCS, (key, text) -> text.replace(
            RETURN_EDGE, "@DocsGraph.Transition(id = RETURN, from = REVIEW, to = REVIEW)"));
        Compilation.Result result = Compilation.compileTyped(sources);
        assertTrue(result.success(), result::describe);
        String selfLoop = result.generated(FxTypes.DOCS_RUNTIME).lines()
            .filter(line -> line.contains(".transition(DocTransition.RETURN, DocStatus.REVIEW, DocStatus.REVIEW)"))
            .findFirst().orElseThrow(() -> new AssertionError(result.generated(FxTypes.DOCS_RUNTIME)));
        assertEquals(1, selfLoop.split("\\.afterCommit\\(", -1).length - 1, selfLoop);
        assertTrue(selfLoop.contains(".afterCommit(\"persist\""), selfLoop);
    }

    @Test void invalidExplicitHookDoesNotFallBackSilently() {
        Compilation.Result result = Compilation.compileTyped(DefaultHookFixtures.sources(
            DefaultHook.PERSIST, EdgeElements.NOTIFIED_TWICE));
        assertFalse(result.success());
        assertTrue(result.hasError(DiagnosticCode.SG607), result::describe);
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME));
    }
}
