package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * How many methods the companion splits a graph into, at the sizes where the number changes: a method holds 100
 * declarations, whatever they declare, and a graph of no more has none of its own. {@link LargeMachineTest} compares
 * the graph such methods build with the one of the DSL.
 */
class GraphPartsTest {

    /** The declarations of {@link TypedFixtures#minimal()}: the initial and terminal states, a policy and an edge. */
    private static final int MINIMAL = 4;

    private static final RenderedType BUILDER =
            new RenderedType("io.github.graphmaquina.dsl.GraphBuilder<Doc, DocStatus, DocTransition>");

    @Test
    void aGraphOfOneHundredDeclarationsHasNoMethodOfItsOwn() throws ReflectiveOperationException {
        Compilation.Result result = Compilation.compileTyped(filled(TypedFixtures.minimal(), 100 - MINIMAL));

        assertEquals(97, structure(result).transitions().size());
        assertFalse(result.generated(FxTypes.DOCS_RUNTIME).contains("Part"), result.generated(FxTypes.DOCS_RUNTIME));
    }

    @Test
    void aGraphOfTwoHundredDeclarationsHasTwo() throws ReflectiveOperationException {
        Compilation.Result result = Compilation.compileTyped(filled(TypedFixtures.minimal(), 200 - MINIMAL));

        assertEquals(197, structure(result).transitions().size());
        String companion = result.generated(FxTypes.DOCS_RUNTIME);
        assertTrue(companion.contains("/** Declarations 101 to 200 of the definition {@code graph(...)} builds, in its"
                + " order. */"), companion);
        assertFalse(companion.contains("Part3"), companion);
    }

    /**
     * One declaration more than a method holds, with every kind of declaration among them: the count the companion
     * is split by is made before any of them is written, and has to be the number that is written.
     */
    @Test
    void everyKindOfDeclarationIsCounted() throws ReflectiveOperationException {
        Compilation.Result result = Compilation.compileTyped(filled(everyKind(), 85));

        assertEquals(91, structure(result).transitions().size());
        String companion = result.generated(FxTypes.DOCS_RUNTIME);
        // Each declaration is one statement of graph(...) and one of structure().
        assertEquals(2 * 101, companion.split(Pattern.quote("graph = graph."), -1).length - 1, companion);
        assertTrue(companion.contains("/** Declarations 101 to 101 of the definition {@code graph(...)} builds, in its"
                + " order. */"), companion);
    }

    /** The facade already has a method that the last of the two would hide, and a static method may not hide it. */
    @Test
    void theMethodsTakeNoNameOfAMethodOfTheFacade() throws ReflectiveOperationException {
        Map<TypeName, String> sources = filled(TypedFixtures.minimal(), 150);
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(FacadeTexts.PUBLISH_LINE, FacadeTexts.PUBLISH_LINE
                + "    default " + BUILDER + " graphPart2(\n"
                + "            " + BUILDER + " graph, DocActions docActions) {\n"
                + "        return graph;\n    }\n"));

        assertEquals(151, structure(Compilation.compileTyped(sources)).transitions().size());
    }

    /**
     * {@link TypedSubmachineTest#bound} with a chain, a cycle allowance, a rejection, two automatic edges and their
     * order, a watch and a sub-machine: 16 declarations, 6 of them edges.
     */
    private static Map<TypeName, String> everyKind() {
        Map<TypeName, String> sources = TypedSubmachineTest.bound(TypedSubmachineTest.BOUND + TypedFixtures.WATCH + """
                @DocsGraph.Reject(from = DRAFT, transition = PUBLISH, reason = "a draft is reviewed first")
                @DocsGraph.Transition(id = RETURN, from = REVIEW, to = DRAFT)
                @DocsGraph.Transition(id = FAST, from = DRAFT, to = PUBLISHED, automatic = true,
                    guards = DocActionsRefs.Approved.class)
                @DocsGraph.Transition(id = SLOW, from = DRAFT, to = PUBLISHED, automatic = true)
                @DocsGraph.AutomaticOrder(from = DRAFT, transitions = {FAST, SLOW})
                """);
        sources.put(FxTypes.DOC_TRANSITION,
                "package fx;\npublic enum DocTransition { SUBMIT, PUBLISH, COMPLETE, RETURN, FAST, SLOW }\n");
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(FacadeTexts.ID_PROPERTY + ")",
                FacadeTexts.ID_PROPERTY + ", " + FacadeTexts.REVIEW_CYCLE + ",\n"
                        + "    automaticChain = io.github.graphmaquina.api.AutomaticChain.ON_ADVANCE)"));
        sources.put(FxTypes.DOC_ACTIONS, sources.get(FxTypes.DOC_ACTIONS).replace("    @GraphAction", """
                    @io.github.graphmaquina.annotation.GraphGuard
                    public io.github.graphmaquina.api.GuardResult approved(
                            io.github.graphmaquina.api.GuardContext<Doc, DocStatus, DocTransition> context) {
                        return io.github.graphmaquina.api.GuardResult.pass();
                    }
                    @GraphAction"""));
        return sources;
    }

    /** {@code sources} with {@code count} more edges on the facade {@code Docs}, each of an identifier of its own. */
    private static Map<TypeName, String> filled(Map<TypeName, String> sources, int count) {
        StringBuilder identifiers = new StringBuilder();
        StringBuilder edges = new StringBuilder();
        for (int index = 0; index < count; index++) {
            identifiers.append(", T").append(index);
            edges.append("@DocsGraph.Transition(id = T").append(index).append(", from = DRAFT, to = PUBLISHED)\n");
        }
        sources.put(FxTypes.DOC_TRANSITION, sources.get(FxTypes.DOC_TRANSITION).replace(" }", identifiers + " }"));
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(FacadeTexts.DECLARATION, edges
                + FacadeTexts.DECLARATION));
        return sources;
    }

    /** The graph {@code DocsRuntime.structure()} builds, once the companion of {@code result} compiled. */
    private static GraphDefinition<?, ?, ?> structure(Compilation.Result result) throws ReflectiveOperationException {
        assertTrue(result.success(), result.describe());
        return CompanionMembers.structure(result, FxTypes.DOCS_RUNTIME);
    }
}
