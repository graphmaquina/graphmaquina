package io.github.graphmaquina.dsl;

import static io.github.graphmaquina.dsl.DocSamples.doc;
import static io.github.graphmaquina.fixtures.DocParts.AUDIT_HOOK;
import static io.github.graphmaquina.fixtures.DocParts.PUBLISH_ACTION;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.RETOUCH;
import static io.github.graphmaquina.fixtures.DocTransition.SEND_BACK;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.SharedReasons.WHY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.ActionRef;
import io.github.graphmaquina.api.AsyncTransitionAction;
import io.github.graphmaquina.api.AsyncTransitionGuard;
import io.github.graphmaquina.api.CommitContext;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardRef;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.PeerView;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.TransitionAction;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.api.TransitionGuard;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.api.WatchCondition;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.error.InvalidGraphException;
import io.github.graphmaquina.fixtures.CallbackNames;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocReasons;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.RecoveryFixtures.PublicationFailures;
import io.github.graphmaquina.fixtures.SharedReasons;
import io.github.graphmaquina.graph.DirectedEdge;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.ConditionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.HookName;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * The graph that {@code StateGraph.define} builds from valid declarations (edges, states, policies and their order,
 * action names, afterCommit hooks, null arguments), and the refusals of a stage used after {@code endTransition()} or
 * {@code build()}.
 */
class GraphBuilderTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        DRAFT_ONLY_GOES_TO_REVIEW("a draft only goes to review"),
        IN_REVIEW_IT_IS_ONLY_PUBLISHED_OR_SENT_BACK("in review it is only published or sent back"),
        ARCHIVED("archived");

        private final String text;
    }

    private static final GuardName PASSES = new GuardName("pass");

    /** A synchronous action that always succeeds, named after its class when no name is given. */
    static final class Publish implements TransitionAction<Doc, DocStatus, DocTransition> {
        @Override
        public ActionOutcome process(TransitionContext<Doc, DocStatus, DocTransition> ctx) {
            return ActionOutcome.ok();
        }
    }

    /** An asynchronous action that always succeeds, named after its class when no name is given. */
    static final class Upload implements AsyncTransitionAction<Doc, DocStatus, DocTransition> {
        @Override
        public CompletableFuture<ActionOutcome> process(TransitionContext<Doc, DocStatus, DocTransition> ctx) {
            return CompletableFuture.completedFuture(ActionOutcome.ok());
        }
    }

    /** An asynchronous guard that always passes, named after its class when no name is given. */
    static final class Licensed implements AsyncTransitionGuard<Doc, DocStatus, DocTransition> {
        @Override
        public CompletableFuture<GuardResult> test(GuardContext<Doc, DocStatus, DocTransition> ctx) {
            return CompletableFuture.completedFuture(GuardResult.pass());
        }
    }

    /** A second asynchronous guard, of another class. */
    static final class Reviewed implements AsyncTransitionGuard<Doc, DocStatus, DocTransition> {
        @Override
        public CompletableFuture<GuardResult> test(GuardContext<Doc, DocStatus, DocTransition> ctx) {
            return CompletableFuture.completedFuture(GuardResult.pass());
        }
    }

    private static final AsyncTransitionAction<Doc, DocStatus, DocTransition> SLOW =
            (TransitionContext<Doc, DocStatus, DocTransition> ctx) ->
                    CompletableFuture.completedFuture(ActionOutcome.ok());

    private static final TransitionGuard<Doc, DocStatus, DocTransition> PASS =
            (GuardContext<Doc, DocStatus, DocTransition> ctx) -> GuardResult.pass();

    private static final AsyncTransitionGuard<Doc, DocStatus, DocTransition> ASYNC_PASS =
            (GuardContext<Doc, DocStatus, DocTransition> ctx) -> CompletableFuture.completedFuture(GuardResult.pass());

    static GraphBuilder<Doc, DocStatus, DocTransition> base() {
        return StateGraph.define(DOCS)
                .initial(DRAFT)
                .terminal(ARCHIVED)
                .allowsCycle(REVIEW)
                .statePolicy(DRAFT, Reason.DRAFT_ONLY_GOES_TO_REVIEW)
                .statePolicy(REVIEW, Reason.IN_REVIEW_IT_IS_ONLY_PUBLISHED_OR_SENT_BACK)
                .statePolicy(PUBLISHED, DocReasons.PUBLISHED_ONLY_ARCHIVES)
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).action(new Publish()).endTransition()
                .transition(SEND_BACK, REVIEW, DRAFT).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition();
    }

    @Test
    void buildsOnlyTheDeclaredEdges() {
        GraphDefinition<Doc, DocStatus, DocTransition> graph = base().build();
        assertEquals(DRAFT, graph.initial());
        assertEquals(Set.of(ARCHIVED), graph.terminals());
        assertEquals(4, graph.transitions().size());
        assertEquals(TransitionKind.MOVE, graph.findTransition(DRAFT, SUBMIT).orElseThrow().kind());
        assertEquals(TransitionKind.ACTION, graph.findTransition(REVIEW, PUBLISH).orElseThrow().kind());
        assertEquals(PUBLISH_ACTION,
                graph.findTransition(REVIEW, PUBLISH).orElseThrow().action().orElseThrow().name());
        assertTrue(graph.findTransition(DRAFT, PUBLISH).isEmpty());
        assertEquals(Reason.DRAFT_ONLY_GOES_TO_REVIEW, graph.policy(DRAFT).reasonFor(PUBLISH));
        assertEquals(List.of(PUBLISH, SEND_BACK),
                graph.outgoingFrom(REVIEW).stream()
                        .map((TransitionSpec<Doc, DocStatus, DocTransition> spec) -> spec.transition()).toList());
        assertEquals(List.of(), graph.outgoingFrom(ARCHIVED));
        assertFalse(graph.hasAsync());
        assertEquals(Optional.empty(), graph.watch(REVIEW));
    }

    @Test
    void theGraphHoldsEveryStateAndEveryDeclaredEdge() {
        GraphDefinition<Doc, DocStatus, DocTransition> graph = base().build();
        assertEquals(List.of(DRAFT, REVIEW, PUBLISHED, ARCHIVED), graph.graph().nodes());
        assertEquals(4, graph.graph().edges().size());
        assertEquals(List.of(new DirectedEdge<>(DRAFT, SUBMIT, REVIEW)), graph.graph().outgoing(DRAFT));
        assertEquals(Set.of(REVIEW), graph.graph().topology().successors(DRAFT));
    }

    /** Public order is origin index, then identifier index, then destination index. */
    @Test
    void edgesAreOrderedByOriginIdentifierAndDestination() {
        GraphDefinition<Doc, DocStatus, DocTransition> graph = StateGraph.define(DOCS)
                .initial(DRAFT).terminal(ARCHIVED).allowsCycle(REVIEW)
                .statePolicy(DRAFT, WHY).statePolicy(REVIEW, WHY).statePolicy(PUBLISHED, WHY)
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .transition(SEND_BACK, REVIEW, DRAFT).endTransition()
                .transition(RETOUCH, DRAFT, ARCHIVED).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .build();
        assertEquals(List.of("DRAFT/SUBMIT", "DRAFT/RETOUCH", "REVIEW/PUBLISH", "REVIEW/SEND_BACK",
                        "PUBLISHED/ARCHIVE"),
                graph.transitions().stream()
                        .map((TransitionSpec<Doc, DocStatus, DocTransition> spec) -> spec.key().toString()).toList());
    }

    @Test
    void toStringSummarisesWithoutMaterialisingPairs() {
        assertEquals("Doc/DocStatus[4 states, 4 transitions]", base().build().toString());
    }

    @Test
    void explicitNameWins() {
        GraphDefinition<Doc, DocStatus, DocTransition> named = StateGraph.define(DOCS)
                .initial(DRAFT).terminal(ARCHIVED).allowsCycle(REVIEW)
                .statePolicy(DRAFT, WHY).statePolicy(REVIEW, WHY).statePolicy(PUBLISHED, WHY)
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED)
                    .action(PUBLISH_ACTION,
                            (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ActionOutcome.ok())
                    .endTransition()
                .transition(SEND_BACK, REVIEW, DRAFT).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .build();
        assertEquals(PUBLISH_ACTION,
                named.findTransition(REVIEW, PUBLISH).orElseThrow().action().orElseThrow().name());
    }

    /** The overloads without a name keep the instance they are given and call it by its class. */
    @Test
    void anAsyncActionAndAsyncGuardsWithoutANameTakeTheirClassName() {
        Upload upload = new Upload();
        Licensed licensed = new Licensed();
        Reviewed reviewed = new Reviewed();
        TransitionSpec<Doc, DocStatus, DocTransition> retouch = base()
                .transition(RETOUCH, DRAFT, ARCHIVED).asyncGuard(licensed).asyncGuard(reviewed).asyncAction(upload)
                .endTransition()
                .build().findTransition(DRAFT, RETOUCH).orElseThrow();
        assertEquals(List.of(new GuardRef.Async<>(new GuardName("Licensed"), licensed),
                        new GuardRef.Async<>(new GuardName("Reviewed"), reviewed)),
                retouch.guards());
        assertEquals(Optional.of(new ActionRef.Async<>(new ActionName("Upload"), upload)), retouch.action());
    }

    @Test
    void buildIsSingleUse() {
        GraphBuilder<Doc, DocStatus, DocTransition> builder = base();
        builder.build();
        assertThrows(IllegalStateException.class, builder::build);
    }

    /** endTransition() turns the draft into its edge once: a later call on that stage could only be lost. */
    @Test
    void aClosedEdgeRefusesEveryFurtherCall() {
        GraphBuilder<Doc, DocStatus, DocTransition> builder = StateGraph.define(DOCS).initial(DRAFT);
        TransitionBuilder<Doc, DocStatus, DocTransition> submit = builder.transition(SUBMIT, DRAFT, REVIEW);
        submit.endTransition();
        IllegalStateException twice = assertThrows(IllegalStateException.class, submit::endTransition);
        assertEquals("endTransition() was already called on DRAFT -SUBMIT-> REVIEW in the graph Doc/DocStatus",
                twice.getMessage());
        List<Executable> late = List.of(
                () -> submit.action(new Publish()),
                () -> submit.action(CallbackNames.PUBLISH, new Publish()),
                () -> submit.asyncAction(SLOW),
                () -> submit.asyncAction(CallbackNames.SLOW, SLOW),
                () -> submit.guard(PASS),
                () -> submit.guard(PASSES, PASS),
                () -> submit.asyncGuard(ASYNC_PASS),
                () -> submit.asyncGuard(PASSES, ASYNC_PASS),
                () -> submit.onFailure(RETOUCH),
                () -> submit.failsOn(IOException.class),
                () -> submit.recover(PublicationFailures.Unavailable.class, RETOUCH),
                () -> submit.recover(PublicationFailures.Unavailable.class, RETOUCH, IOException.class),
                () -> submit.recover(PublicationFailures.Unavailable.class, RETOUCH, List.of(IOException.class)),
                () -> submit.timeout(Duration.ofSeconds(1)),
                () -> submit.afterCommit(AUDIT_HOOK, (Doc doc) -> { }),
                () -> submit.afterCommitWith(AUDIT_HOOK,
                        (Doc doc, CommitContext<DocStatus, DocTransition> commit) -> { }));
        for (Executable call : late) {
            assertEquals(twice.getMessage(), assertThrows(IllegalStateException.class, call).getMessage());
        }
    }

    /** The same refusal for a guard declared with the types it propagates and for the two kind marks. */
    @Test
    void aClosedEdgeRefusesAGuardThatPropagatesAndTheKindMarks() {
        TransitionBuilder<Doc, DocStatus, DocTransition> submit =
                StateGraph.define(DOCS).initial(DRAFT).transition(SUBMIT, DRAFT, REVIEW);
        submit.endTransition();
        List<Executable> late = List.of(
                () -> submit.guard(PASSES, PASS, List.of(IOException.class)),
                () -> submit.asyncGuard(PASSES, ASYNC_PASS, List.of(IOException.class)),
                submit::gate,
                submit::external);
        for (Executable call : late) {
            assertEquals("endTransition() was already called on DRAFT -SUBMIT-> REVIEW in the graph Doc/DocStatus",
                    assertThrows(IllegalStateException.class, call).getMessage());
        }
    }

    /** build() reads every declaration once: after it, a declaration on any stage could only be lost. */
    @Test
    void everyStageRefusesDeclarationsAfterBuild() {
        GraphBuilder<Doc, DocStatus, DocTransition> builder = base();
        WatchBuilder<Doc, DocStatus, DocTransition, Doc, DocStatus, DocTransition> watch =
                builder.watch(REVIEW, DOCS, (Doc doc) -> List.of(), (Doc doc) -> Optional.empty());
        WatchRuleBuilder<Doc, DocStatus, DocTransition, Doc, DocStatus, DocTransition> rule =
                watch.when(WatchCondition.allIn(PUBLISHED));
        rule.execute(PUBLISH).endWatch();
        builder.build();
        List<Executable> onTheGraph = List.of(
                () -> builder.initial(REVIEW),
                () -> builder.terminal(PUBLISHED),
                () -> builder.allowsCycle(DRAFT),
                () -> builder.statePolicy(ARCHIVED, Reason.ARCHIVED),
                () -> builder.reject(DRAFT, PUBLISH, DocReasons.NOT_YET),
                () -> builder.transition(RETOUCH, DRAFT, ARCHIVED),
                () -> builder.watch(DRAFT, DOCS, (Doc doc) -> List.of(), (Doc doc) -> Optional.empty()),
                builder::build);
        for (Executable call : onTheGraph) {
            assertEquals(RefusalTexts.DOC_GRAPH_ALREADY_BUILT,
                    assertThrows(IllegalStateException.class, call).getMessage());
        }
        List<Executable> onTheWatch = List.of(
                () -> watch.when(WatchCondition.anyIn(ARCHIVED)),
                () -> watch.when(new ConditionName("stalled"), (Doc doc, Collection<? extends Doc> peers,
                        PeerView<Doc, DocStatus, DocTransition> view) -> true),
                () -> rule.execute(SEND_BACK));
        for (Executable call : onTheWatch) {
            assertEquals("build() was already called on the graph Doc/DocStatus, so the watch of REVIEW can no longer"
                    + " change", assertThrows(IllegalStateException.class, call).getMessage());
        }
    }

    /** A draft still open when build() fails is refused too: retrying it would only feed a spent builder. */
    @Test
    void anOpenEdgeRefusesEveryCallOnceBuildHasFailed() {
        GraphBuilder<Doc, DocStatus, DocTransition> builder = base();
        TransitionBuilder<Doc, DocStatus, DocTransition> retouch = builder.transition(RETOUCH, DRAFT, ARCHIVED);
        assertEquals(List.of(DiagnosticCode.SG507),
                assertThrows(InvalidGraphException.class, builder::build).codes());
        for (Executable call : List.<Executable>of(() -> retouch.guard(PASS), retouch::endTransition)) {
            assertEquals("build() was already called on the graph Doc/DocStatus, so DRAFT -RETOUCH-> ARCHIVED can no"
                    + " longer change", assertThrows(IllegalStateException.class, call).getMessage());
        }
        assertEquals(RefusalTexts.DOC_GRAPH_ALREADY_BUILT,
                assertThrows(IllegalStateException.class, builder::build).getMessage());
    }

    @Test
    void rejectsNullArguments() {
        NullPointerException error = assertThrows(NullPointerException.class, () -> StateGraph.define(null));
        assertTrue(error.getMessage().startsWith("key"), error.getMessage());
        assertTrue(assertThrows(NullPointerException.class, () -> base().transition(SUBMIT, DRAFT, null))
                .getMessage().startsWith("to"));
        assertTrue(assertThrows(NullPointerException.class, () -> base().statePolicy(DRAFT, (String) null))
                .getMessage().startsWith("otherwise"));
        assertTrue(assertThrows(NullPointerException.class, () -> base().statePolicy(DRAFT, (SharedReasons) null))
                .getMessage().startsWith("otherwise"));
        assertTrue(assertThrows(NullPointerException.class, () -> base().reject(DRAFT, null, WHY))
                .getMessage().startsWith("transition"));
    }

    @Test
    void afterCommitIsStoredOnEveryKindOfEdge() {
        List<String> seen = new ArrayList<>();
        GraphDefinition<Doc, DocStatus, DocTransition> graph = StateGraph.define(DOCS)
                .initial(DRAFT).terminal(ARCHIVED)
                .statePolicy(DRAFT, WHY).statePolicy(REVIEW, WHY).statePolicy(PUBLISHED, WHY)
                .transition(SUBMIT, DRAFT, REVIEW)
                    .afterCommit(new HookName("noteReview"), (Doc doc) -> seen.add("review")).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED)
                    .action(CallbackNames.PUBLISH,
                            (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> ActionOutcome.ok())
                    .afterCommit(new HookName("notePublished"), (Doc doc) -> seen.add("published")).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .build();
        assertEquals(new HookName("noteReview"),
                graph.findTransition(DRAFT, SUBMIT).orElseThrow().afterCommit().orElseThrow().name());
        assertEquals(new HookName("notePublished"),
                graph.findTransition(REVIEW, PUBLISH).orElseThrow().afterCommit().orElseThrow().name());
        assertTrue(graph.findTransition(PUBLISHED, ARCHIVE).orElseThrow().afterCommit().isEmpty());
        graph.findTransition(DRAFT, SUBMIT).orElseThrow().afterCommit().orElseThrow()
                .run(doc(DRAFT), new CommitContext<>(DRAFT, SUBMIT, REVIEW, TransitionKind.MOVE, false));
        assertEquals(List.of("review"), seen);
    }

    @Test
    void afterCommitTwiceOnTheSameEdgeIsAnError() {
        assertThrows(IllegalStateException.class, () -> StateGraph.define(DOCS)
                .initial(DRAFT)
                .transition(SUBMIT, DRAFT, REVIEW).afterCommit(new HookName("a"), (Doc doc) -> { })
                .afterCommit(new HookName("b"), (Doc doc) -> { }));
    }
}
