package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The sub-machine annotations of a pair are vocabulary like any other: written anywhere but a facade they are
 * {@code SG606}, and on the facade of another machine that facade's builder refuses them as {@code SG606}, so the
 * machine they belong to is never left out of the generation without a word.
 */
class MisplacedSubmachineVocabularyTest {

    /** One sub-machine of {@code Docs} over {@code Pages}, typed with the states and identifiers of both. */
    private static final String SUBMACHINE = """
            @DocsPages.Submachine(state = DocStatus.REVIEW,
                exits = @DocsPages.Exit(on = PageStatus.DONE, transition = DocTransition.PUBLISH))
            """;

    @Test
    void refusesSubmachineVocabularyOnTypesThatAreNoFacade() {
        Map<TypeName, String> sources = TypedFixtures.watching();
        sources.put(new TypeName("fx.DocService"), "package fx;\n/** A service that is not a machine facade. */\n"
                + SUBMACHINE + "public final class DocService { }\n");
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace("    @DocsGraph.Transition(id = SUBMIT",
                "    /** A nested type that is not a machine facade. */\n"
                        + SUBMACHINE.indent(4) + SUBMACHINE.indent(4) + "    interface Nested { }\n"
                        + "    @DocsGraph.Transition(id = SUBMIT"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(2, result.countError(DiagnosticCode.SG606), result.describe());
        assertEquals(2, result.errors().size(), result.describe());
        assertTrue(result.errors().stream().anyMatch((String error) -> error.contains("fx.DocsPages.Submachine is read")
                && error.contains("never read on fx.DocService")), result.describe());
        assertTrue(result.errors().stream().anyMatch(
                (String error) -> error.contains("fx.DocsPages.Submachines is read")
                        && error.contains("never read on fx.Docs.Nested")), result.describe());
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
    }

    @Test
    void refusesSubmachineVocabularyOfAnotherMachineOnAFacade() {
        Map<TypeName, String> sources = TypedFixtures.watching();
        sources.put(FxTypes.PAGES, sources.get(FxTypes.PAGES).replace(FacadeTexts.GENERATED_MACHINE,
                "@GenerateGraphApi\n" + SUBMACHINE + SUBMACHINE));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG606
                + "] fx.DocsPages.Submachine is the vocabulary of a pair of fx.Docs, not of fx.Pages",
                "[" + DiagnosticCode.SG606
                        + "] fx.DocsPages.Submachine is the vocabulary of a pair of fx.Docs, not of fx.Pages"),
                result.errors(), result.describe());
        assertFalse(result.hasGenerated(FxTypes.DOCS_RUNTIME), result.describe());
        assertFalse(result.hasGenerated(FxTypes.PAGES_RUNTIME), result.describe());
    }
}
