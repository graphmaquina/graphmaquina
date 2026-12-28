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
 * The {@code state} of a generated {@code StatePolicy} is an array: one policy may word the refusals of several states,
 * and a single state still compiles with Java's array shorthand. A state named twice, in one policy or in two, is
 * {@code SG102}.
 */
class StatePolicyArrayTest {

    private static final FacadeHeader DEFINITION = new FacadeHeader("""
            @DocsGraph.Definition(initial = DRAFT, terminals = RETIRED,
                state = DocRefs.Status.class, id = DocRefs.Id.class)
            @DocsGraph.Transition(id = RETIRE, from = PUBLISHED, to = RETIRED)
            """);

    private static Map<TypeName, String> sources(String policies) {
        Map<TypeName, String> sources = TypedFixtures.graph(DEFINITION.with(policies),
                TypedFixtures.REVIEW_OPERATIONS);
        sources.put(FxTypes.DOC_STATUS, Fixtures.DOC_STATES_WITH_RETIRED);
        sources.put(FxTypes.DOC_TRANSITION, """
                package fx;
                public enum DocTransition { SUBMIT, PUBLISH, RETIRE }
                """);
        sources.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);
        sources.put(FxTypes.CONSUMER, """
                package fx;
                import java.util.List;
                public final class Consumer {
                    private Consumer() { }
                    public static List<String> run() {
                        return List.of(
                                DocsRuntime.structure().policy(DocStatus.DRAFT).reasonFor(DocTransition.RETIRE).text(),
                                DocsRuntime.structure().policy(DocStatus.REVIEW).reasonFor(DocTransition.RETIRE).text(),
                                DocsRuntime.structure().policy(DocStatus.PUBLISHED)
                                        .reasonFor(DocTransition.SUBMIT).text());
                    }
                }
                """);
        return sources;
    }

    @Test
    void oneStatePolicyCoversSeveralStates() throws Exception {
        Compilation.Result result = Compilation.compileTyped(sources("""
                @DocsGraph.StatePolicy(state = {DRAFT, REVIEW}, otherwise = Refusal.DOC_IN_WORK_MOVES_FORWARD)
                @DocsGraph.StatePolicy(state = PUBLISHED, otherwise = Refusal.PUBLICATION_RETIRED)
                """));

        assertTrue(result.success(), result.describe());
        assertEquals(List.of("a doc in work moves forward", "a doc in work moves forward", "a publication is retired"),
                result.run(FxTypes.CONSUMER));
    }

    @Test
    void aSingleStateStillCompiles() {
        Compilation.Result result = Compilation.compileTyped(sources("""
                @DocsGraph.StatePolicy(state = DRAFT, otherwise = Refusal.DRAFT_SUBMITTED)
                @DocsGraph.StatePolicy(state = REVIEW, otherwise = Refusal.REVIEW_PUBLISHED)
                @DocsGraph.StatePolicy(state = PUBLISHED, otherwise = Refusal.PUBLICATION_RETIRED)
                """));

        assertTrue(result.success(), result.describe());
    }

    @Test
    void aStateTwiceInOnePolicyIsSg102() {
        Compilation.Result result = Compilation.compileTyped(sources("""
                @DocsGraph.StatePolicy(state = {DRAFT, DRAFT, REVIEW}, otherwise = Refusal.DOC_IN_WORK_MOVES_FORWARD)
                @DocsGraph.StatePolicy(state = PUBLISHED, otherwise = Refusal.PUBLICATION_RETIRED)
                """));

        assertFalse(result.success(), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG102), result.describe());
        assertTrue(result.errors().stream().anyMatch(
                (String error) -> error.contains("the state DRAFT declares two policies")), result.describe());
    }

    @Test
    void aStateInTwoPoliciesIsSg102() {
        Compilation.Result result = Compilation.compileTyped(sources("""
                @DocsGraph.StatePolicy(state = {DRAFT, REVIEW}, otherwise = Refusal.DOC_IN_WORK_MOVES_FORWARD)
                @DocsGraph.StatePolicy(state = {REVIEW, PUBLISHED}, otherwise = Refusal.DOC_MOVES_ON)
                """));

        assertFalse(result.success(), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG102), result.describe());
        assertTrue(result.errors().stream().anyMatch(
                (String error) -> error.contains("the state REVIEW declares two policies")), result.describe());
    }
}
