package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.codegen.name.BinaryName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.error.InvalidGraphException;
import io.github.graphmaquina.name.StateName;
import java.lang.reflect.InvocationTargetException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The frontend builds the model the generators read from the vocabulary generated for the machine. Every
 * structural rule holds with the code the catalogue gives it, and what the language itself refuses is left to
 * javac.
 */
class TypedMachineProcessorTest {

    /** The operations of that fixture: a move into the review and the action that publishes it. */
    private static final FacadeMembers OPERATIONS = TypedFixtures.operations(EdgeElements.NONE);

    /**
     * The companion keeps the operations of the facade and implements the selector every facade inherits,
     * {@code execute(entity, transition)}, which is what a facade preserves; the graph it builds calls the very method
     * the action symbol names. The checks are written on the declarations, not on any mention of a name, because an
     * operation is implemented by delegating to the state machine's own {@code execute}.
     */
    @Test
    void compilesMachineAndPreservesFacade() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.minimal());
        assertTrue(result.success(), result.describe());
        assertTrue(result.hasGenerated(FxTypes.DOCS_RUNTIME));
        String companion = result.generated(FxTypes.DOCS_RUNTIME);
        assertTrue(companion.contains("public Outcome<Doc, DocStatus, DocTransition> publish(Doc doc)"), companion);
        assertTrue(companion.contains(
                "public Outcome<Doc, DocStatus, DocTransition> execute(Doc entity, DocTransition transition)"),
                companion);
        assertTrue(companion.contains(".action(new ActionName(\"publish\"), (context) -> docActions.publish(context))"),
                companion);
    }

    @Test
    void reportsMoreThanOneFailureTargetAsInvalidCardinality() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                TypedFixtures.operations(EdgeElements.TWO_FAILURE_ROUTES)));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG607), result.describe());
    }

    @Test
    void leavesAStateOfAnotherMachineToJavac() {
        Map<TypeName, String> sources = TypedFixtures.graph(
                TypedFixtures.REVIEW_HEADER.replace(FacadeTexts.STARTS_AT_DRAFT, "initial = PageStatus.OPEN"),
                OPERATIONS);
        sources.put(FxTypes.PAGE_STATUS, Fixtures.PAGE_STATUS);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertFalse(result.success(), result.describe());
        assertEquals(List.of(), result.codedErrors(), result.describe());
        assertTrue(result.errors().stream().anyMatch(error ->
                error.contains("incompatible types: fx.PageStatus cannot be converted to fx.DocStatus")),
                result.describe());
    }

    @Test
    void refusesTheVocabularyOfAnotherMachine() {
        Map<TypeName, String> sources = TypedFixtures.graph(TypedFixtures.REVIEW_HEADER.with(
                "@DraftsGraph.StatePolicy(state = PUBLISHED, otherwise = Refusal.BORROWED)\n"),
                OPERATIONS);
        sources.put(FxTypes.DRAFTS, """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;
                import static fx.DocStatus.*;
                import static fx.DocTransition.*;
                @GenerateGraphApi(reasons = Refusal.class)
                @DraftsGraph.Definition(initial = DRAFT, terminals = PUBLISHED,
                    state = DocRefs.Status.class, id = DocRefs.Id.class)
                @DraftsGraph.StatePolicy(state = DRAFT, otherwise = Refusal.DRAFT_PUBLISHED)
                @DraftsGraph.StatePolicy(state = REVIEW, otherwise = Refusal.REVIEW_PUBLISHED)
                public interface Drafts extends Machine<Doc, DocStatus, DocTransition> {
                    @DraftsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)
                    Outcome<Doc, DocStatus, DocTransition> submit(Doc doc);
                    @DraftsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED, \
                action = DocActionsRefs.Publish.class)
                    Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
                }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG606), result.describe());
    }

    /**
     * An element the vocabulary requires is javac's own error, reported at the declaration that omits it. The
     * identifier is that element now: an absent action means the edge runs none.
     */
    @Test
    void leavesATransitionWithoutItsIdentifierToJavac() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                new FacadeMembers("""
                    @DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW)
                    Outcome<Doc, DocStatus, DocTransition> submit(Doc doc);
                    @DocsGraph.Transition(from = REVIEW, to = PUBLISHED, action = DocActionsRefs.Publish.class)
                    Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
                """)));

        assertFalse(result.success(), result.describe());
        assertEquals(List.of(), result.codedErrors(), result.describe());
        assertTrue(result.errors().stream().anyMatch(error ->
                error.contains("is missing a default value for the element 'id'")), result.describe());
    }

    @Test
    void readsATransitionWithoutAnActionAsAMove() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(
                TypedFixtures.REVIEW_CYCLE_HEADER, OPERATIONS));

        assertTrue(result.success(), result.describe());
        assertTrue(result.generated(FxTypes.DOCS_RUNTIME)
                .contains(".transition(DocTransition.RETURN, DocStatus.REVIEW, DocStatus.DRAFT).endTransition()"),
                result.generated(FxTypes.DOCS_RUNTIME));
    }

    @Test
    void keepsTheOriginalNamesOfTheMembersItCalls() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                TypedFixtures.operations(EdgeElements.GUARD_AND_NOTIFIED)));

        assertTrue(result.success(), result.describe());
        String companion = result.generated(FxTypes.DOCS_RUNTIME);
        assertTrue(companion.contains(".guard(new GuardName(\"approved\"), (context) -> docActions.approved(context))"),
                companion);
        assertTrue(companion.contains(".afterCommit(new HookName(\"notified\"), (doc) -> docActions.notified(doc))"),
                companion);
    }

    @Test
    void reportsAGuardAskedTwice() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                TypedFixtures.operations(EdgeElements.GUARD_TWICE)));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG105), result.describe());
    }

    @Test
    void keepsTheFailsOnRestrictions() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                TypedFixtures.operations(EdgeElements.FAILS_ON_RUNTIME_EXCEPTION)));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG302), result.describe());
    }

    @Test
    void reportsAStateWithoutAPolicy() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(new FacadeHeader("""
                @DocsGraph.Definition(initial = DRAFT, terminals = PUBLISHED,
                    state = DocRefs.Status.class, id = DocRefs.Id.class)
                @DocsGraph.StatePolicy(state = DRAFT, otherwise = Refusal.DRAFT_SENT_TO_REVIEW)
                """), OPERATIONS));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG701), result.describe());
    }

    /** The simple name is the state enum's in the companion, so the reason enum called like it is written whole. */
    @Test
    void anEnumOfAnotherPackageWithTheNameOfTheStateEnumIsQualified() throws Exception {
        assertGivesTheReason(new TypeName("why.DocStatus"), new SpelledName("why.DocStatus"));
    }

    /** So is one called like a type that every companion imports. */
    @Test
    void anEnumOfAnotherPackageWithTheNameOfATypeTheCompanionImportsIsQualified() throws Exception {
        assertGivesTheReason(new TypeName("why.GraphBuilder"), new SpelledName("why.GraphBuilder"));
    }

    /** The companion holds its graph in a variable {@code graph}, which would hide an enum of that name. */
    @Test
    void aReasonEnumNamedLikeAVariableOfTheCompanionIsNamed() throws Exception {
        assertGivesTheReason(new TypeName("why.graph"), new SpelledName("graph"));
    }

    /** The companion implements the facade, so it inherits the enum nested there and writes its simple name. */
    @Test
    void aReasonEnumNestedInTheMachineIsNamed() throws Exception {
        Map<TypeName, String> sources = withReasons(new SpelledName("Docs.Why"), TypedFixtures.minimal());
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(FacadeTexts.PUBLISH_LINE,
                FacadeTexts.PUBLISH_LINE + reasons(new SimpleName("Why"), "publish it, then finish")));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
        assertPolicy(result, FxTypes.DOCS_RUNTIME, DocStates.DRAFT, new SpelledName("Why"));
        assertSame(only(result.load(new BinaryName("fx.Docs$Why"))),
                policy(result, FxTypes.DOCS_RUNTIME, DocStates.DRAFT));
    }

    /** Each companion imports the enum, and the two graphs give the same constant. */
    @Test
    void twoMachinesShareAReasonEnum() throws Exception {
        TypeName shared = new TypeName("why.Shared");
        Map<TypeName, String> sources = withReasons(SpelledName.of(shared), TypedFixtures.minimal());
        sources.putAll(withReasons(SpelledName.of(shared), Fixtures.shop()));
        sources.put(shared, declaring(shared, "one reason for both"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
        for (TypeName companion : List.of(FxTypes.DOCS_RUNTIME, ShopTypes.ORDERS_RUNTIME)) {
            assertTrue(result.generated(companion).contains("\nimport why.Shared;\n"), result.generated(companion));
        }
        assertPolicy(result, FxTypes.DOCS_RUNTIME, DocStates.DRAFT, new SpelledName("Shared"));
        assertPolicy(result, ShopTypes.ORDERS_RUNTIME, new StateName("NEW"), new SpelledName("Shared"));
        assertSame(policy(result, FxTypes.DOCS_RUNTIME, DocStates.DRAFT),
                policy(result, ShopTypes.ORDERS_RUNTIME, new StateName("NEW")));
    }

    /**
     * Neither the generator nor the processor runs the enum, so neither knows the text of a constant: the compilation
     * passes and the graph the companion declares is refused by {@code build()}, as one written with the DSL is, once
     * per state and per rejection.
     */
    @Test
    void aBlankTextOfAnAnnotatedMachineIsRefusedWhenItsGraphIsBuilt() {
        TypeName blank = new TypeName("why.Blank");
        Map<TypeName, String> sources = withReasons(SpelledName.of(blank), TypedFixtures.graph(
                TypedFixtures.REVIEW_HEADER.with(
                        "@DocsGraph.Reject(from = DRAFT, transition = PUBLISH, reason = Refusal.PUBLISH_IT_FIRST)\n"),
                OPERATIONS));
        sources.put(blank, declaring(blank, " "));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
        InvocationTargetException failure = assertThrows(InvocationTargetException.class,
                () -> CompanionMembers.structure(result, FxTypes.DOCS_RUNTIME));
        InvalidGraphException refused = assertInstanceOf(InvalidGraphException.class, failure.getCause());
        assertEquals(List.of(
                new InvalidGraphException.Problem(DiagnosticCode.SG103, "the policy of DRAFT has a blank reason"),
                new InvalidGraphException.Problem(DiagnosticCode.SG103,
                        "the rejection of PUBLISH in DRAFT has a blank reason"),
                new InvalidGraphException.Problem(DiagnosticCode.SG103, "the policy of REVIEW has a blank reason")),
                refused.problems());
    }

    /**
     * The smallest machine, whose reasons are the enum {@code reasons}, compiles; its companion names the constant of
     * its policy through {@code spelled} and builds a graph that gives that very constant.
     */
    private static void assertGivesTheReason(TypeName reasons, SpelledName spelled) throws Exception {
        Map<TypeName, String> sources = withReasons(SpelledName.of(reasons), TypedFixtures.minimal());
        sources.put(reasons, declaring(reasons, "publish it to finish"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
        assertPolicy(result, FxTypes.DOCS_RUNTIME, DocStates.DRAFT, spelled);
        assertSame(only(result.load(reasons)), policy(result, FxTypes.DOCS_RUNTIME, DocStates.DRAFT));
    }

    /** {@code graph(...)} and {@code structure()} of {@code companion} give {@code state} the constant of the enum. */
    private static void assertPolicy(Compilation.Result result, TypeName companion, StateName state,
            SpelledName spelled) {
        String source = result.generated(companion);
        assertEquals(2, CompanionMembers.occurrences(source,
                "Status." + state + ", " + spelled + ".ONLY_REASON);\n"), source);
    }

    /** The reason the graph of {@code companion} refuses for in {@code state}. */
    private static RejectionReason policy(Compilation.Result result, TypeName companion, StateName state)
            throws ReflectiveOperationException {
        return otherwise(CompanionMembers.structure(result, companion), state);
    }

    private static <S extends Enum<S>> RejectionReason otherwise(GraphDefinition<?, S, ?> graph, StateName state) {
        return graph.policy(Enum.valueOf(graph.key().states(), state.value())).otherwise();
    }

    /** The one constant of {@code reasons}. */
    private static Object only(Class<?> reasons) {
        return reasons.getEnumConstants()[0];
    }

    /** {@code sources} whose machines give the one constant of the enum {@code reasons} wherever they give a reason. */
    private static Map<TypeName, String> withReasons(SpelledName reasons, Map<TypeName, String> sources) {
        Map<TypeName, String> replaced = new LinkedHashMap<>();
        sources.forEach((TypeName type, String source) -> replaced.put(type, source
                .replaceAll("\\b(fx\\.)?Refusal\\.class", reasons + ".class")
                .replaceAll("\\b(fx\\.)?Refusal\\.[A-Z_]+", reasons + ".ONLY_REASON")));
        return replaced;
    }

    /** The source of {@code type}, an enum of a named package whose one reason reads {@code words}. */
    private static String declaring(TypeName type, String words) {
        return Fixtures.declaring(type.topLevelPackage()) + reasons(type.simpleName(), words);
    }

    /** The enum {@code name} of rejection reasons, whose one constant has a body and reads {@code words}. */
    private static String reasons(SimpleName name, String words) {
        return """
                public enum %s implements io.github.graphmaquina.api.RejectionReason {
                    ONLY_REASON { @Override public String text() { return "%s"; } }
                }
                """.formatted(name, words);
    }

    /** A self-loop is a real edge now; only the cycle it takes part in has to be authorised. */
    @Test
    void reportsAnUnauthorisedSelfLoop() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                OPERATIONS.replace("from = REVIEW, to = PUBLISHED", "from = REVIEW, to = REVIEW")));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG204), result.describe());
    }

    @Test
    void reportsATerminalStateThatStillExits() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(
                TypedFixtures.REVIEW_HEADER.replace(FacadeTexts.ENDS_PUBLISHED, "terminals = {REVIEW, PUBLISHED}"),
                OPERATIONS));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG202), result.describe());
    }

    @Test
    void reportsARejectionOfAnIdentifierThatIsAlsoDeclared() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(
                TypedFixtures.REVIEW_HEADER.with(
                        "@DocsGraph.Reject(from = DRAFT, transition = SUBMIT, reason = Refusal.ALREADY_A_MOVE)\n"),
                OPERATIONS));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG702), result.describe());
    }

    @Test
    void reportsAnUnreachableState() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                new FacadeMembers("""
                    @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED, \
                action = DocActionsRefs.Publish.class)
                    Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
                """)));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG203), result.describe());
    }

    @Test
    void reportsAnUndeclaredCycle() {
        Compilation.Result result = Compilation.compileTyped(TypedFixtures.graph(TypedFixtures.REVIEW_HEADER,
                OPERATIONS.with("""
                    @DocsGraph.Transition(id = RETURN, from = REVIEW, to = DRAFT)
                    Outcome<Doc, DocStatus, DocTransition> reject(Doc doc);
                """)));

        assertFalse(result.success(), result.describe());
        assertTrue(result.hasError(DiagnosticCode.SG204), result.describe());
    }
}
