package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.runtime.Role.CHILD;
import static io.github.graphmaquina.runtime.Role.ROOT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CascadePolicy;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.name.ActionName;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** A retained action context cannot enlarge the log after phase 2 has fixed the changes it will write. */
class CommitCascadeTest {

    /** The callback of the commit that tries to stage a hop. */
    private enum CommitCallback { GETTER, SETTER }

    /** Each callback of the commit, with each method that cascades. */
    static Stream<Arguments> callbacksThatCascade() {
        return Stream.of(CommitCallback.values()).flatMap((CommitCallback callback) ->
                Stream.of(CascadeCall.values()).map((CascadeCall cascade) -> Arguments.of(callback, cascade)));
    }

    @ParameterizedTest
    @MethodSource("callbacksThatCascade")
    void aCommitCallbackCannotStageAnotherHop(CommitCallback callback, CascadeCall cascade) {
        Doc root = ROOT.doc(DRAFT);
        Doc child = CHILD.doc(DRAFT);
        AtomicReference<Optional<TransitionContext<Doc, DocStatus, DocTransition>>> retained =
                new AtomicReference<>(Optional.empty());
        List<IllegalStateException> refused = new ArrayList<>();
        Runnable attempt = () -> tryToCascadeFromTheRetainedContext(retained, cascade, child, refused);
        GraphDefinition<Doc, DocStatus, DocTransition> graph = graphWhoseRootRetainsItsContext(root, retained);
        try (MachineRegistry registry = registryWhoseCallbackAttempts(graph, root, retained, callback, attempt)) {
            Outcome<Doc, DocStatus, DocTransition> outcome = registry.of(DOCS).execute(root, SUBMIT);
            assertInstanceOf(Outcome.Applied.class, outcome);
            assertEquals(1, refused.size());
            assertEquals(REVIEW, root.status());
            assertEquals(DRAFT, child.status());
            assertEquals(1, outcome.records().size());
            assertEquals(1, outcome.flow().trail().size());
            assertEquals(Optional.empty(), outcome.flow().get(FlowKeys.CHILD));
        }
    }

    private static void tryToCascadeFromTheRetainedContext(
            AtomicReference<Optional<TransitionContext<Doc, DocStatus, DocTransition>>> retained, CascadeCall cascade,
            Doc child, List<IllegalStateException> refused) {
        try {
            TransitionContext<Doc, DocStatus, DocTransition> context = retained.get().orElseThrow();
            if (cascade == CascadeCall.SINGLE) {
                context.cascade(DOCS, child, SUBMIT);
            } else {
                context.cascadeAll(DOCS, List.of(child), SUBMIT, CascadePolicy.COLLECT);
            }
        } catch (IllegalStateException failure) {
            refused.add(failure);
        }
    }

    /** SUBMIT keeps the context of the root's action, and writes a note in the flow of any other entity. */
    private static GraphDefinition<Doc, DocStatus, DocTransition> graphWhoseRootRetainsItsContext(Doc root,
            AtomicReference<Optional<TransitionContext<Doc, DocStatus, DocTransition>>> retained) {
        return docStates()
                .transition(SUBMIT, DRAFT, REVIEW)
                .action(new ActionName("remember"), (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                    if (ctx.entity() == root) {
                        retained.set(Optional.of(ctx));
                    } else {
                        ctx.flow().put(FlowKeys.CHILD, "the child ran");
                    }
                    return ActionOutcome.ok();
                }).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .transition(ARCHIVE, DRAFT, ARCHIVED).endTransition().build();
    }

    /** The root's state getter, or its setter, runs {@code attempt} as {@code callback} says. */
    private static MachineRegistry registryWhoseCallbackAttempts(GraphDefinition<Doc, DocStatus, DocTransition> graph,
            Doc root, AtomicReference<Optional<TransitionContext<Doc, DocStatus, DocTransition>>> retained,
            CommitCallback callback, Runnable attempt) {
        return MachineRegistry.builder()
                .add(StateMachines.from(graph).state((Doc entity) -> {
                    if (attemptsFromTheGetter(entity, root, retained, callback)) {
                        attempt.run();
                    }
                    return entity.status();
                }, (Doc entity, DocStatus state) -> {
                    entity.setStatus(state);
                    if (entity == root && callback == CommitCallback.SETTER) {
                        attempt.run();
                    }
                }).identity(Doc::id).recordTrail()).build();
    }

    private static boolean attemptsFromTheGetter(Doc entity, Doc root,
            AtomicReference<Optional<TransitionContext<Doc, DocStatus, DocTransition>>> retained,
            CommitCallback callback) {
        return entity == root && retained.get().isPresent() && callback == CommitCallback.GETTER;
    }
}
