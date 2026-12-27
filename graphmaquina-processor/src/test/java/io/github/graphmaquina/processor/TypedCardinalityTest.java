package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.diagnostic.DiagnosticCode;
import org.junit.jupiter.api.Test;

/**
 * An element the model holds at most once is declared as an array with an empty default, because an annotation
 * cannot express "zero or one" otherwise. None and one are the two declarations that mean something; more than
 * one is refused as {@code SG607} instead of being read as the first, or the last, of them.
 */
class TypedCardinalityTest {

    /** A graph whose review returns to the draft, so a failure route out of the review has somewhere to go. */
    private static final FacadeHeader HEADER =
            TypedFixtures.RETURNING_HEADER.with(FacadeTexts.RETURN_EDGE + "\n");

    @Test
    void readsNoneOneAndRefusesTwoFailureTargets() {
        Compilation.Result none = Compilation.compileTyped(TypedFixtures.graph(HEADER,
                TypedFixtures.operations(EdgeElements.NONE)));
        assertTrue(none.success(), none.describe());
        assertFalse(none.generated(FxTypes.DOCS_RUNTIME).contains(".onFailure("), none.generated(FxTypes.DOCS_RUNTIME));

        Compilation.Result one = Compilation.compileTyped(TypedFixtures.graph(HEADER,
                TypedFixtures.operations(EdgeElements.FAILURE_ROUTE)));
        assertTrue(one.success(), one.describe());
        assertTrue(one.generated(FxTypes.DOCS_RUNTIME).contains(".onFailure(DocTransition.RETURN)"),
                one.generated(FxTypes.DOCS_RUNTIME));

        Compilation.Result many = Compilation.compileTyped(TypedFixtures.graph(HEADER,
                TypedFixtures.operations(EdgeElements.TWO_FAILURE_ROUTES)));
        assertFalse(many.success(), many.describe());
        assertTrue(many.hasError(DiagnosticCode.SG607), many.describe());
    }

    @Test
    void readsNoneOneAndRefusesTwoCommitHooks() {
        Compilation.Result none = Compilation.compileTyped(TypedFixtures.graph(HEADER,
                TypedFixtures.operations(EdgeElements.NONE)));
        assertTrue(none.success(), none.describe());
        assertFalse(none.generated(FxTypes.DOCS_RUNTIME).contains(".afterCommit("),
                none.generated(FxTypes.DOCS_RUNTIME));

        Compilation.Result one = Compilation.compileTyped(TypedFixtures.graph(HEADER,
                TypedFixtures.operations(EdgeElements.NOTIFIED)));
        assertTrue(one.success(), one.describe());
        assertTrue(one.generated(FxTypes.DOCS_RUNTIME).contains(".afterCommit(new HookName(\"notified\")"),
                one.generated(FxTypes.DOCS_RUNTIME));

        Compilation.Result many = Compilation.compileTyped(TypedFixtures.graph(HEADER,
                TypedFixtures.operations(EdgeElements.NOTIFIED_TWICE)));
        assertFalse(many.success(), many.describe());
        assertTrue(many.hasError(DiagnosticCode.SG607), many.describe());
    }

    @Test
    void readsNoneOneAndRefusesTwoTimeouts() {
        Compilation.Result none = Compilation.compileTyped(TypedFixtures.graph(HEADER,
                TypedFixtures.archive(EdgeElements.NONE)));
        assertTrue(none.success(), none.describe());
        assertFalse(none.generated(FxTypes.DOCS_RUNTIME).contains(".timeout("), none.generated(FxTypes.DOCS_RUNTIME));

        Compilation.Result one = Compilation.compileTyped(TypedFixtures.graph(HEADER,
                TypedFixtures.archive(EdgeElements.TWO_SECOND_TIMEOUT)));
        assertTrue(one.success(), one.describe());
        assertTrue(one.generated(FxTypes.DOCS_RUNTIME).contains(".timeout(Duration.parse(\"PT2S\"))"),
                one.generated(FxTypes.DOCS_RUNTIME));

        Compilation.Result many = Compilation.compileTyped(TypedFixtures.graph(HEADER,
                TypedFixtures.archive(EdgeElements.TWO_TIMEOUTS)));
        assertFalse(many.success(), many.describe());
        assertTrue(many.hasError(DiagnosticCode.SG607), many.describe());
    }

    @Test
    void readsNoneOneAndRefusesTwoActionsOfATransition() {
        Compilation.Result none = Compilation.compileTyped(TypedFixtures.graph(HEADER,
                TypedFixtures.operations(EdgeElements.NONE)));
        assertTrue(none.success(), none.describe());
        assertTrue(none.generated(FxTypes.DOCS_RUNTIME).contains(
                ".transition(DocTransition.RETURN, DocStatus.REVIEW, DocStatus.DRAFT).endTransition()"),
                none.generated(FxTypes.DOCS_RUNTIME));

        Compilation.Result one = Compilation.compileTyped(TypedFixtures.graph(
                HEADER.replace("to = DRAFT)", "to = DRAFT, action = DocActionsRefs.Publish.class)"),
                TypedFixtures.operations(EdgeElements.NONE)));
        assertTrue(one.success(), one.describe());
        assertTrue(one.generated(FxTypes.DOCS_RUNTIME).contains(
                ".transition(DocTransition.RETURN, DocStatus.REVIEW, DocStatus.DRAFT)"
                        + ".action(new ActionName(\"publish\")"),
                one.generated(FxTypes.DOCS_RUNTIME));

        Compilation.Result many = Compilation.compileTyped(TypedFixtures.graph(
                HEADER.replace("to = DRAFT)",
                        "to = DRAFT, action = {DocActionsRefs.Publish.class, DocActionsRefs.Publish.class})"),
                TypedFixtures.operations(EdgeElements.NONE)));
        assertFalse(many.success(), many.describe());
        assertTrue(many.hasError(DiagnosticCode.SG607), many.describe());
    }
}
