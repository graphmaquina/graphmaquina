package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * What the processor reads of the {@code automaticChain} element of the {@code Definition} and what it generates for
 * it: the setting on the graph of an {@code ON_ADVANCE} machine, nothing for the default, the outline rules that
 * judge it on the {@code Definition}, and the generated set that chains only on {@code advance}.
 */
class TypedAutomaticChainTest {

    /** The start of the {@code Definition}, which the element is written after. */
    private static final String DEFINITION = "@DocsGraph.Definition(";

    /**
     * What the {@code Definition} declares of the chain. The element is written as an author does, by the qualified
     * name, since the facade imports no such type.
     */
    @RequiredArgsConstructor
    private enum Chain {

        OMITTED(""),
        ON_ADVANCE("automaticChain = io.github.graphmaquina.api.AutomaticChain.ON_ADVANCE, "),
        AFTER_COMMIT("automaticChain = io.github.graphmaquina.api.AutomaticChain.AFTER_COMMIT, ");

        private final String element;

        /** {@code header} with this element in its {@code Definition}. */
        private FacadeHeader in(FacadeHeader header) {
            return header.replace(DEFINITION, DEFINITION + element);
        }
    }

    /** The submit operation, and a publish that is automatic when {@code automatic} is true. */
    private static FacadeMembers operations(boolean automatic) {
        return new FacadeMembers("""
                @DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)
                Outcome<Doc, DocStatus, DocTransition> submit(Doc doc);
                @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED, automatic = %b,
                    action = DocActionsRefs.Publish.class)
                Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
                """.formatted(automatic));
    }

    /** The machine that declares {@code chain}, with an automatic publish. */
    private static Compilation.Result compile(Chain chain) {
        return Compilation.compileTyped(
                TypedFixtures.graph(chain.in(TypedFixtures.STRAIGHT_HEADER), operations(true)));
    }

    @Test
    void onAdvanceGeneratesTheSetting() {
        Compilation.Result result = compile(Chain.ON_ADVANCE);

        assertTrue(result.success(), result.describe());
        String generated = result.generated(FxTypes.DOCS_RUNTIME);
        int structure = CompanionMembers.structureIndex(generated);
        String call = ".automaticChain(AutomaticChain.ON_ADVANCE)";
        assertTrue(generated.substring(0, structure).contains(call), generated);
        assertTrue(generated.substring(structure).contains(call), generated);
        assertTrue(generated.contains("import io.github.graphmaquina.api.AutomaticChain;"), generated);
    }

    @Test
    void theDefaultGeneratesNothing() {
        Compilation.Result implicit = compile(Chain.OMITTED);
        Compilation.Result explicit = compile(Chain.AFTER_COMMIT);

        assertTrue(implicit.success(), implicit.describe());
        assertTrue(explicit.success(), explicit.describe());
        assertFalse(implicit.generated(FxTypes.DOCS_RUNTIME).contains("automaticChain"));
        assertFalse(explicit.generated(FxTypes.DOCS_RUNTIME).contains("automaticChain"));
    }

    @Test
    void onAdvanceWithoutAutomaticEdgesIsReportedOnTheDefinition() {
        Compilation.Result result = Compilation.compileTyped(Fixtures.withDocs(
                Chain.ON_ADVANCE.in(Fixtures.DOCS_HEADER), Fixtures.DOCS_BODY));

        assertTrue(result.hasError(DiagnosticCode.SG110), result.describe());
        assertEquals(Fixtures.HEADER_LINE, result.lineOf(DiagnosticCode.SG110), result.describe());
    }

    /** A manual publish whose failure route continues into the draft, whose submit is the automatic edge. */
    @Test
    void aContinuingRouteOnAManualEdgeIsReported() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(
                Chain.ON_ADVANCE.in(TypedFixtures.RETURNING_HEADER).with("""
                @DocsGraph.Transition(id = RETURN, from = REVIEW, to = DRAFT)
                @DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW, automatic = true)
                """), new FacadeMembers("""
                @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED,
                    action = DocActionsRefs.Publish.class, onFailure = RETURN, onFailureContinues = true)
                Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
                """)));

        assertTrue(result.hasError(DiagnosticCode.SG306), result.describe());
    }

    /** The commit of an operation chains no doc, and {@code advance} runs the whole ladder to its end. */
    @Test
    void theGeneratedSetChainsOnlyOnAdvance() throws Exception {
        Compilation.Result result = Compilation.compileTyped(ladder());

        assertTrue(result.success(), result.describe());
        assertEquals("REVIEW ARCHIVED", result.run(FxTypes.SCENARIO));
    }

    /** A set over a ladder of two automatic edges after the manual submit, and the scenario that runs it. */
    private static Map<TypeName, String> ladder() {
        Map<TypeName, String> sources = TypedFixtures.graph(Chain.ON_ADVANCE.in(TypedFixtures.STRAIGHT_HEADER)
                .replace(FacadeTexts.ENDS_PUBLISHED, FacadeTexts.ENDS_ARCHIVED).with("""
                @DocsGraph.StatePolicy(state = PUBLISHED, otherwise = "a published document is archived")
                @DocsGraph.Transition(id = SLOW, from = PUBLISHED, to = ARCHIVED, automatic = true)
                """), operations(true));
        sources.put(FxTypes.DOC_TRANSITION, """
                package fx;
                /** Identifiers of the ladder. */
                public enum DocTransition { SUBMIT, PUBLISH, RETURN, SLOW }
                """);
        sources.put(FxTypes.DOC_STATUS, """
                package fx;
                /** States of the ladder. */
                public enum DocStatus { DRAFT, REVIEW, PUBLISHED, ARCHIVED }
                """);
        sources.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);
        sources.put(FxTypes.SCENARIO, """
                package fx;
                public final class Scenario {
                    public static String run() {
                        try (Library library = LibraryRuntime.builder(new DocActions()).build()) {
                            Doc doc = new Doc();
                            library.docs().submit(doc);
                            String committed = doc.status().name();
                            library.docs().advance(doc);
                            return committed + " " + doc.status().name();
                        }
                    }
                }
                """);
        return sources;
    }
}
