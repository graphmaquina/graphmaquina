package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.DocParts.ARCHIVE_ACTION;
import static io.github.graphmaquina.fixtures.DocParts.PUBLISH_ACTION;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.DISCARD;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SEND_BACK;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.Keys.ITEMS;
import static io.github.graphmaquina.fixtures.OrderReasons.PACKING_FIRST;
import static io.github.graphmaquina.fixtures.SharedReasons.NOT_READY;
import static io.github.graphmaquina.runtime.GivenReasons.PERSISTENCE_UNAVAILABLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CommitContext;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.error.AfterCommitException;
import io.github.graphmaquina.fixtures.CallbackNames;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.Item;
import io.github.graphmaquina.fixtures.ItemStatus;
import io.github.graphmaquina.fixtures.ItemTransition;
import io.github.graphmaquina.fixtures.OrderReasons;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.HookName;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * What an {@code afterCommitWith} hook receives and when: the context (origin, identifier, destination, kind and
 * terminal flag) of a direct hop, a failure route, an asynchronous action and a cascaded hop, the committed state a
 * failing hook leaves, and the declaration rules for hook names and for the one hook an edge may carry.
 */
class CommitContextHooksTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        DRAFT_MOVES_FORWARD("a draft moves forward");

        private final String text;
    }

    private static final ActionName PACK_ACTION = new ActionName("pack");
    private static final ActionName CLOSE_ACTION = new ActionName("close");
    private static final HookName COMMITTED_HOOK = new HookName("committed");
    private static final HookName CLOSED_HOOK = new HookName("closed");
    private static final HookName PLAIN_HOOK = new HookName("plain");
    private static final HookName CONTEXTUAL_HOOK = new HookName("contextual");

    /** A hop as its hook sees it: what the context says of it, and the state the entity is in when the hook runs. */
    private record SeenHop<S, T>(S from, T transition, S to, TransitionKind kind, boolean terminal, S state) {

        static <S extends Enum<S>, T extends Enum<T>> SeenHop<S, T> of(CommitContext<S, T> context, S state) {
            return new SeenHop<>(context.from(), context.transition(), context.to(), context.kind(),
                    context.isTerminal(), state);
        }
    }

    @Test
    void snapshotsTerminalDeclarationsMadeAfterTheHookAndBeforeBuild() {
        List<SeenHop<DocStatus, DocTransition>> seen = new ArrayList<>();
        GraphBuilder<Doc, DocStatus, DocTransition> builder = StateGraph.define(DOCS).initial(DRAFT)
                .statePolicy(DRAFT, Reason.DRAFT_MOVES_FORWARD);
        builder.transition(SUBMIT, DRAFT, REVIEW)
                .afterCommitWith(new HookName("review"),
                        (doc, context) -> seen.add(SeenHop.of(context, doc.status())))
                .endTransition()
                .transition(PUBLISH, DRAFT, PUBLISHED).endTransition()
                .transition(DISCARD, DRAFT, ARCHIVED).endTransition();
        builder.terminal(REVIEW).terminal(PUBLISHED).terminal(ARCHIVED);
        GraphDefinition<Doc, DocStatus, DocTransition> graph = builder.build();
        machine(graph).execute(new Doc(1, DRAFT), SUBMIT);
        assertEquals(List.of(new SeenHop<>(DRAFT, SUBMIT, REVIEW, TransitionKind.MOVE, true, REVIEW)), seen);
        assertTrue(graph.terminals().contains(REVIEW));
    }

    @Test
    void failureRouteReceivesItsOwnContextAndIgnoredOrRejectedCallsRunNoHook() {
        List<SeenHop<DocStatus, DocTransition>> seen = new ArrayList<>();
        StateMachine<Doc, DocStatus, DocTransition> machine = machine(graph((doc, context) ->
                seen.add(SeenHop.of(context, doc.status())), true));
        Doc doc = new Doc(1, REVIEW);
        assertInstanceOf(Outcome.Failed.class, machine.execute(doc, PUBLISH));
        assertEquals(List.of(new SeenHop<>(REVIEW, SEND_BACK, ARCHIVED, TransitionKind.MOVE, true, ARCHIVED)), seen);
        assertInstanceOf(Outcome.Ignored.class, machine.reevaluate(doc));
        assertInstanceOf(Outcome.Rejected.class, machine.execute(doc, SUBMIT));
        assertEquals(1, seen.size());
    }

    @Test
    void asyncActionDeliversItsContextAfterCommit() {
        List<SeenHop<DocStatus, DocTransition>> seen = new ArrayList<>();
        StateMachine<Doc, DocStatus, DocTransition> machine = machine(graph((doc, context) ->
                seen.add(SeenHop.of(context, doc.status())), false));
        assertInstanceOf(Outcome.Applied.class, machine.async().execute(new Doc(1, REVIEW), PUBLISH).join());
        assertEquals(List.of(new SeenHop<>(REVIEW, PUBLISH, PUBLISHED, TransitionKind.ACTION, false, PUBLISHED)), seen);
    }

    @Test
    void contextualHookFailureKeepsCommittedStateAndExceptionDetails() {
        IllegalStateException boom = new IllegalStateException(PERSISTENCE_UNAVAILABLE);
        StateMachine<Doc, DocStatus, DocTransition> machine = machine(graph((doc, context) -> { throw boom; }, false));
        Doc doc = new Doc(1, DRAFT);
        AfterCommitException error = assertThrows(AfterCommitException.class, () -> machine.execute(doc, SUBMIT));
        assertSame(boom, error.getCause());
        assertEquals(COMMITTED_HOOK, error.hook());
        assertEquals(DRAFT, error.hop().from());
        assertEquals(REVIEW, error.hop().to());
        assertEquals(SUBMIT, error.hop().transition());
        assertEquals(REVIEW, doc.status());
    }

    @Test
    void plainAndContextualHooksCountAsOneHookPerEdge() {
        assertThrows(IllegalStateException.class, () -> StateGraph.define(DOCS)
                .transition(SUBMIT, DRAFT, REVIEW).afterCommit(PLAIN_HOOK, doc -> { })
                .afterCommitWith(CONTEXTUAL_HOOK, (doc, context) -> { }));
        assertThrows(IllegalStateException.class, () -> StateGraph.define(DOCS)
                .transition(SUBMIT, DRAFT, REVIEW).afterCommitWith(CONTEXTUAL_HOOK, (doc, context) -> { })
                .afterCommit(PLAIN_HOOK, doc -> { }));
    }

    @Test
    void cascadedHopsKeepTheirOwnContextEvenWhenTheEntityAlreadyHasItsFinalState() {
        List<SeenHop<?, ?>> seen = new ArrayList<>();
        BiConsumer<Item, CommitContext<ItemStatus, ItemTransition>> hook =
                (item, context) -> seen.add(SeenHop.of(context, item.status()));
        GraphDefinition<Item, ItemStatus, ItemTransition> items = items(hook);
        Item item = new Item(1, ItemStatus.PENDING, Optional.empty());
        GraphDefinition<Doc, DocStatus, DocTransition> docs = docStates()
                .transition(SUBMIT, DRAFT, REVIEW).action(PACK_ACTION, context -> {
                    context.cascade(ITEMS, item, ItemTransition.START_PACKING);
                    context.cascade(ITEMS, item, ItemTransition.PACK);
                    return ActionOutcome.ok();
                }).afterCommitWith(new HookName("root"),
                        (doc, context) -> seen.add(SeenHop.of(context, doc.status()))).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .build();
        try (MachineRegistry registry = MachineRegistry.builder()
                .add(StateMachines.from(docs).state(Doc::status, Doc::setStatus).identity(Doc::id))
                .add(StateMachines.from(items).state(Item::status, Item::setStatus).identity(Item::id)).build()) {
            assertInstanceOf(Outcome.Applied.class, registry.of(DOCS).execute(new Doc(1, DRAFT), SUBMIT));
            assertEquals(List.of(new SeenHop<>(DRAFT, SUBMIT, REVIEW, TransitionKind.ACTION, false, REVIEW),
                    new SeenHop<>(ItemStatus.PENDING, ItemTransition.START_PACKING, ItemStatus.PACKING,
                            TransitionKind.MOVE, false, ItemStatus.PACKED),
                    new SeenHop<>(ItemStatus.PACKING, ItemTransition.PACK, ItemStatus.PACKED,
                            TransitionKind.MOVE, true, ItemStatus.PACKED)), seen);
        }
    }

    @Test
    void actionEdgesReportTerminalDestinationsOnDirectHopsAndFailureRoutes() {
        List<SeenHop<DocStatus, DocTransition>> seen = new ArrayList<>();
        BiConsumer<Doc, CommitContext<DocStatus, DocTransition>> hook =
                (doc, context) -> seen.add(SeenHop.of(context, doc.status()));
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docStates()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED)
                    .action(PUBLISH_ACTION, context -> ActionOutcome.failed(NOT_READY.text()))
                    .onFailure(DISCARD).endTransition()
                .transition(DISCARD, REVIEW, ARCHIVED).action(CLOSE_ACTION, context -> ActionOutcome.ok())
                    .afterCommitWith(CLOSED_HOOK, hook).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).action(ARCHIVE_ACTION, context -> ActionOutcome.ok())
                    .afterCommitWith(new HookName("archived"), hook).endTransition()
                .build();
        StateMachine<Doc, DocStatus, DocTransition> machine = machine(graph);
        assertInstanceOf(Outcome.Failed.class, machine.execute(new Doc(1, REVIEW), PUBLISH));
        assertInstanceOf(Outcome.Applied.class, machine.execute(new Doc(2, PUBLISHED), ARCHIVE));
        assertEquals(List.of(new SeenHop<>(REVIEW, DISCARD, ARCHIVED, TransitionKind.ACTION, true, ARCHIVED),
                new SeenHop<>(PUBLISHED, ARCHIVE, ARCHIVED, TransitionKind.ACTION, true, ARCHIVED)), seen);
    }

    @Test
    void blankHookNamesFailWhenDeclaredRatherThanAtBuild() {
        assertThrows(IllegalArgumentException.class, () -> StateGraph.define(DOCS)
                .transition(SUBMIT, DRAFT, REVIEW).afterCommit(new HookName(" "), doc -> { }));
        assertThrows(IllegalArgumentException.class, () -> StateGraph.define(DOCS)
                .transition(SUBMIT, DRAFT, REVIEW).afterCommitWith(new HookName(" "), (doc, context) -> { }));
    }

    /**
     * A failure route discards every hop the failed action had cascaded: the peer is read back at its committed
     * state, the hooks of the discarded hops never run, and only the recovering edge reports a context.
     */
    @Test
    void aFailureRouteDiscardsTheCascadedHopsAndTheirHooks() {
        List<Object> seen = new ArrayList<>();
        BiConsumer<Item, CommitContext<ItemStatus, ItemTransition>> itemHook =
                (item, context) -> seen.add(SeenHop.of(context, item.status()));
        GraphDefinition<Item, ItemStatus, ItemTransition> items = items(itemHook);
        Item item = new Item(1, ItemStatus.PENDING, Optional.empty());
        GraphDefinition<Doc, DocStatus, DocTransition> docs = docStates()
                .transition(SUBMIT, DRAFT, REVIEW).action(PACK_ACTION, context -> {
                    context.cascade(ITEMS, item, ItemTransition.START_PACKING);
                    context.cascade(ITEMS, item, ItemTransition.PACK);
                    return ActionOutcome.failed("nothing to pack");
                }).afterCommitWith(CallbackNames.SUBMITTED,
                        (doc, context) -> seen.add(SeenHop.of(context, doc.status())))
                    .onFailure(DISCARD).endTransition()
                .transition(DISCARD, DRAFT, ARCHIVED).action(CLOSE_ACTION, context -> {
                    seen.add(context.peer(ITEMS).stateOf(item));
                    return ActionOutcome.ok();
                }).afterCommitWith(CLOSED_HOOK,
                        (doc, context) -> seen.add(SeenHop.of(context, doc.status())))
                    .endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .build();
        try (MachineRegistry registry = MachineRegistry.builder()
                .add(StateMachines.from(docs).state(Doc::status, Doc::setStatus).identity(Doc::id))
                .add(StateMachines.from(items).state(Item::status, Item::setStatus).identity(Item::id)).build()) {
            Doc doc = new Doc(1, DRAFT);
            Outcome<Doc, DocStatus, DocTransition> outcome = registry.of(DOCS).execute(doc, SUBMIT);
            assertInstanceOf(Outcome.Failed.class, outcome);
            Outcome.Failed<Doc, DocStatus, DocTransition> failed =
                    (Outcome.Failed<Doc, DocStatus, DocTransition>) outcome;
            assertEquals(List.of(ItemStatus.PENDING,
                    new SeenHop<>(DRAFT, DISCARD, ARCHIVED, TransitionKind.ACTION, true, ARCHIVED)), seen);
            assertEquals(ItemStatus.PENDING, item.status());
            assertEquals(ARCHIVED, doc.status());
            assertEquals(List.of(DISCARD), failed.records().stream().map(record -> record.transition()).toList());
        }
    }

    /** The item machine: PENDING -START_PACKING-> PACKING -PACK-> PACKED, each hop with {@code hook}. */
    private static GraphDefinition<Item, ItemStatus, ItemTransition> items(
            BiConsumer<Item, CommitContext<ItemStatus, ItemTransition>> hook) {
        return StateGraph.define(ITEMS)
                .initial(ItemStatus.PENDING).terminal(ItemStatus.PACKED).terminal(ItemStatus.CANCELLED)
                .statePolicy(ItemStatus.PENDING, PACKING_FIRST)
                .statePolicy(ItemStatus.PACKING, OrderReasons.NOT_BACK_TO_PENDING)
                .transition(ItemTransition.START_PACKING, ItemStatus.PENDING, ItemStatus.PACKING)
                    .afterCommitWith(new HookName("packing"), hook).endTransition()
                .transition(ItemTransition.CANCEL, ItemStatus.PENDING, ItemStatus.CANCELLED).endTransition()
                .transition(ItemTransition.PACK, ItemStatus.PACKING, ItemStatus.PACKED)
                    .afterCommitWith(new HookName("packed"), hook).endTransition()
                .build();
    }

    private static GraphDefinition<Doc, DocStatus, DocTransition> graph(
            BiConsumer<Doc, CommitContext<DocStatus, DocTransition>> hook, boolean fail) {
        return docStates()
                .transition(SUBMIT, DRAFT, REVIEW).afterCommitWith(COMMITTED_HOOK, hook).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).asyncAction(PUBLISH_ACTION, context ->
                        CompletableFuture.completedFuture(
                                fail ? ActionOutcome.failed(NOT_READY.text()) : ActionOutcome.ok()))
                    .afterCommitWith(COMMITTED_HOOK, hook).onFailure(SEND_BACK).endTransition()
                .transition(SEND_BACK, REVIEW, ARCHIVED).afterCommitWith(COMMITTED_HOOK, hook).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).afterCommitWith(COMMITTED_HOOK, hook).endTransition()
                .build();
    }

    private static StateMachine<Doc, DocStatus, DocTransition> machine(
            GraphDefinition<Doc, DocStatus, DocTransition> graph) {
        return StateMachines.from(graph).state(Doc::status, Doc::setStatus).asyncTimeout(Duration.ofSeconds(5)).build();
    }
}
