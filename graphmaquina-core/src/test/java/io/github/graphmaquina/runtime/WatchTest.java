package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.DocParts.ALWAYS;
import static io.github.graphmaquina.fixtures.DocParts.RULE;
import static io.github.graphmaquina.fixtures.DocParts.SUBMIT_ACTION;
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
import static io.github.graphmaquina.fixtures.Keys.ITEMS;
import static io.github.graphmaquina.fixtures.Keys.ORDERS;
import static io.github.graphmaquina.runtime.GivenReasons.LEDGER_DOWN;
import static io.github.graphmaquina.runtime.Role.BYSTANDER;
import static io.github.graphmaquina.runtime.Role.CHILD;
import static io.github.graphmaquina.runtime.Role.MOVED;
import static io.github.graphmaquina.runtime.Role.OBSERVER;
import static io.github.graphmaquina.runtime.Role.OWNER;
import static io.github.graphmaquina.runtime.Role.PEER;
import static io.github.graphmaquina.runtime.Role.ROOT;
import static io.github.graphmaquina.runtime.ThrownNames.withCause;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.IgnoreReason;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.PeerView;
import io.github.graphmaquina.api.Reaction;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.api.TransitionRecord;
import io.github.graphmaquina.api.WatchCondition;
import io.github.graphmaquina.error.AfterCommitException;
import io.github.graphmaquina.error.ReentrantTransitionException;
import io.github.graphmaquina.error.StateMachineException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.error.UninitializedStateException;
import io.github.graphmaquina.error.WatchChainExceededException;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.GuardProbe;
import io.github.graphmaquina.fixtures.Item;
import io.github.graphmaquina.fixtures.ItemStatus;
import io.github.graphmaquina.fixtures.ItemTransition;
import io.github.graphmaquina.fixtures.Order;
import io.github.graphmaquina.fixtures.OrderGraphs;
import io.github.graphmaquina.fixtures.OrderStatus;
import io.github.graphmaquina.fixtures.OrderTransition;
import io.github.graphmaquina.fixtures.Probe;
import io.github.graphmaquina.name.ConditionName;
import io.github.graphmaquina.name.HookName;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * Watches over the order and item fixtures, and over a doc machine that watches itself: which commits notify a watch,
 * the reactions an outcome carries, a failed or unreadable reaction, manual reevaluation, the bounded reaction chain,
 * the reads a rule makes, the input a reaction runs with, and the watch functions that cannot start a transition on
 * the thread that runs them.
 */
class WatchTest {

    /** A hook that ran, with the doc it ran for. */
    private record HookRun(HookName hook, Doc doc) { }

    /** A state that the setter wrote on a doc. */
    private record Write(Doc doc, DocStatus status) { }

    private static final HookName ON_REVIEW = new HookName("onReview");
    private static final HookName ON_DRAFT = new HookName("onDraft");
    private static final HookName ON_RETOUCH = new HookName("onRetouch");

    final Probe<Order, OrderStatus, OrderTransition> shipOrder = new Probe<>();
    final Probe<Order, OrderStatus, OrderTransition> cancelOrder = new Probe<>();
    final GuardProbe<Order, OrderStatus, OrderTransition> retryBudget = new GuardProbe<>();
    final GuardProbe<Order, OrderStatus, OrderTransition> allPacked = new GuardProbe<>();
    final Probe<Item, ItemStatus, ItemTransition> packItem = new Probe<>();
    final MachineRegistry registry = MachineRegistry.builder()
            .add(StateMachines.from(OrderGraphs.order(
                            (TransitionContext<Order, OrderStatus, OrderTransition> ctx) ->
                                    CompletableFuture.completedFuture(ActionOutcome.ok()),
                            shipOrder, cancelOrder, retryBudget, allPacked))
                    .state(Order::status, Order::setStatus).identity(Order::id).asyncTimeout(Duration.ofSeconds(5)))
            .add(StateMachines.from(OrderGraphs.item(packItem))
                    .state(Item::status, Item::setStatus).identity(Item::id))
            .build();
    final StateMachine<Order, OrderStatus, OrderTransition> orders = registry.of(ORDERS);
    final StateMachine<Item, ItemStatus, ItemTransition> items = registry.of(ITEMS);
    final List<HookRun> hooks = new ArrayList<>();
    final List<Write> writes = new ArrayList<>();
    /** The hook that throws, if the test named one. */
    Optional<HookName> failingHook = Optional.empty();

    /** Records the hook that ran and throws from the one the test named, to stop the root before its watches. */
    private void hook(HookName name, Doc doc) {
        hooks.add(new HookRun(name, doc));
        if (failingHook.equals(Optional.of(name))) {
            throw new IllegalStateException(LEDGER_DOWN);
        }
    }

    /**
     * A registry of one machine watching itself: a doc that moves resolves the observer as its owner only when
     * its identity is the watched one, and the observer reacts from PUBLISHED. An absent notification is then
     * observable, because a notification would archive the observer.
     */
    private MachineRegistry docsWatching(Doc observer, Role watched,
            Probe<Doc, DocStatus, DocTransition> onSubmit) {
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docStates().allowsCycle(REVIEW)
                .transition(SUBMIT, DRAFT, REVIEW).action(SUBMIT_ACTION, onSubmit)
                    .afterCommit(ON_REVIEW, (Doc doc) -> hook(ON_REVIEW, doc)).endTransition()
                .transition(SEND_BACK, REVIEW, DRAFT)
                    .afterCommit(ON_DRAFT, (Doc doc) -> hook(ON_DRAFT, doc)).endTransition()
                .transition(RETOUCH, REVIEW, REVIEW)
                    .afterCommit(ON_RETOUCH, (Doc doc) -> hook(ON_RETOUCH, doc)).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .watch(PUBLISHED, DOCS, (Doc doc) -> List.of(doc),
                        (Doc moved) -> moved.id().equals(watched.id()) ? Optional.of(observer) : Optional.<Doc>empty())
                    .when(ALWAYS, (Doc doc, Collection<? extends Doc> peers,
                            PeerView<Doc, DocStatus, DocTransition> view) -> true)
                        .execute(ARCHIVE)
                    .endWatch()
                .build();
        return MachineRegistry.builder()
                .add(StateMachines.from(graph).state(Doc::status, (Doc doc, DocStatus status) -> {
                    writes.add(new Write(doc, status));
                    doc.setStatus(status);
                }).identity(Doc::id))
                .build();
    }

    /**
     * A registry of one doc machine whose watch, from PUBLISHED, runs the test's {@code peersOf}, {@code ownerOf} and
     * condition, and archives the owner when the condition holds.
     */
    private static MachineRegistry docsWatchingThrough(Function<Doc, List<Doc>> peersOf,
                                                       Function<Doc, Optional<Doc>> ownerOf,
                                                       WatchCondition<Doc, Doc, DocStatus, DocTransition> condition) {
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docStates()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .watch(PUBLISHED, DOCS, peersOf, ownerOf)
                    .when(RULE, condition).execute(ARCHIVE)
                    .endWatch()
                .build();
        return MachineRegistry.builder()
                .add(StateMachines.from(graph).state(Doc::status, Doc::setStatus).identity(Doc::id))
                .build();
    }

    /**
     * A reaction as {@code Done <outcome's status>} or {@code Aborted <cause's simple name>}, followed by
     * {@code caused by <simple name>} when that cause carries one.
     */
    private static String describe(Reaction reaction) {
        return switch (reaction) {
            case Reaction.Done done -> "Done " + done.outcome().status().name();
            case Reaction.Aborted aborted -> "Aborted " + withCause(aborted.cause());
        };
    }

    private static List<MachineKey<?, ?, ?>> keysOf(List<TransitionRecord<?, ?, ?>> records) {
        List<MachineKey<?, ?, ?>> keys = new ArrayList<>();
        for (TransitionRecord<?, ?, ?> record : records) {
            keys.add(record.key());
        }
        return keys;
    }

    /** What a reevaluation runs of the application. */
    private enum Step {
        STATE, IDENTITY, PEERS_OF, FIRST_RULE, SECOND_RULE;

        private Call of(Doc doc) { return new Call(this, doc); }
    }

    /** A step that ran, with the doc it ran for. */
    private record Call(Step step, Doc doc) { }

    @Test
    void watchReadsCallIdentityBeforeEveryCommittedStateRead() {
        List<Call> calls = new ArrayList<>();
        Doc owner = OWNER.doc(PUBLISHED);
        Doc peer = PEER.doc(REVIEW);
        boolean[] nullIdentity = {false};
        GraphDefinition<Doc, DocStatus, DocTransition> graph = graphWhoseWatchReadsThePeerTwice(calls, peer);
        try (MachineRegistry docs = MachineRegistry.builder().add(StateMachines.from(graph)
                .state((Doc doc) -> { calls.add(Step.STATE.of(doc)); return doc.status(); }, Doc::setStatus)
                .identity((Doc doc) -> {
                    calls.add(Step.IDENTITY.of(doc));
                    return nullIdentity[0] ? null : doc.id();
                })).build()) {
            Outcome.Ignored<?, ?, ?> outcome = assertInstanceOf(Outcome.Ignored.class,
                    docs.of(DOCS).reevaluate(owner));
            assertEquals(IgnoreReason.NO_RULE_MATCHED, outcome.reason());
            assertEquals(List.of(Step.STATE.of(owner), Step.PEERS_OF.of(owner), Step.FIRST_RULE.of(owner),
                    Step.IDENTITY.of(peer), Step.STATE.of(peer), Step.IDENTITY.of(peer), Step.STATE.of(peer),
                    Step.SECOND_RULE.of(owner), Step.IDENTITY.of(peer), Step.STATE.of(peer)), calls);
            calls.clear();
            nullIdentity[0] = true;
            TransitionAbortedException identityError = assertThrows(TransitionAbortedException.class,
                    () -> docs.of(DOCS).reevaluate(owner));
            NullPointerException nullIdentityCause =
                    assertInstanceOf(NullPointerException.class, identityError.getCause());
            assertEquals("identity of " + DOCS + " returned null", nullIdentityCause.getMessage());
            assertEquals(List.of(Step.STATE.of(owner), Step.PEERS_OF.of(owner), Step.FIRST_RULE.of(owner),
                    Step.IDENTITY.of(peer)), calls);
            calls.clear();
            nullIdentity[0] = false;
            peer.setStatus(null);
            TransitionAbortedException uninitialized = assertThrows(TransitionAbortedException.class,
                    () -> docs.of(DOCS).reevaluate(owner));
            assertInstanceOf(UninitializedStateException.class, uninitialized.getCause());
            assertEquals(List.of(Step.STATE.of(owner), Step.PEERS_OF.of(owner), Step.FIRST_RULE.of(owner),
                    Step.IDENTITY.of(peer), Step.STATE.of(peer)), calls);
        }
    }

    /** A watch from PUBLISHED on {@code peer} alone, whose two rules note themselves in {@code calls} and say no. */
    private static GraphDefinition<Doc, DocStatus, DocTransition> graphWhoseWatchReadsThePeerTwice(
            List<Call> calls, Doc peer) {
        return docStates()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .watch(PUBLISHED, DOCS, (Doc doc) -> { calls.add(Step.PEERS_OF.of(doc)); return List.of(peer); },
                        (Doc doc) -> Optional.<Doc>empty())
                    .when(new ConditionName("first"), (Doc doc, Collection<? extends Doc> peers,
                            PeerView<Doc, DocStatus, DocTransition> view) -> {
                        calls.add(Step.FIRST_RULE.of(doc));
                        assertEquals(DOCS, view.key());
                        assertEquals(REVIEW, view.stateOf(peer));
                        peer.setStatus(PUBLISHED);
                        assertEquals(PUBLISHED, view.stateOf(peer));
                        return false;
                    }).execute(ARCHIVE)
                    .when(new ConditionName("second"), (Doc doc, Collection<? extends Doc> peers,
                            PeerView<Doc, DocStatus, DocTransition> view) -> {
                        calls.add(Step.SECOND_RULE.of(doc));
                        assertEquals(PUBLISHED, view.stateOf(peer));
                        return false;
                    }).execute(ARCHIVE)
                .endWatch().build();
    }

    @Test
    void theCommittedViewRejectsANullPeerBeforeAnyIdentityCall() {
        List<Call> calls = new ArrayList<>();
        Doc peer = PEER.doc(REVIEW);
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docStates()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .watch(PUBLISHED, DOCS, (Doc doc) -> List.of(peer), (Doc doc) -> Optional.<Doc>empty())
                    .when(new ConditionName("null peer"), (Doc doc, Collection<? extends Doc> peers,
                            PeerView<Doc, DocStatus, DocTransition> view) -> {
                        NullPointerException error = assertThrows(NullPointerException.class,
                                () -> view.stateOf(null));
                        assertEquals("peer is marked non-null but is null", error.getMessage());
                        return false;
                    }).execute(ARCHIVE)
                .endWatch().build();
        try (MachineRegistry docs = MachineRegistry.builder().add(StateMachines.from(graph)
                .state(Doc::status, Doc::setStatus)
                .identity((Doc doc) -> { calls.add(Step.IDENTITY.of(doc)); return doc.id(); })).build()) {
            Outcome.Ignored<?, ?, ?> outcome = assertInstanceOf(Outcome.Ignored.class,
                    docs.of(DOCS).reevaluate(OWNER.doc(PUBLISHED)));
            assertEquals(IgnoreReason.NO_RULE_MATCHED, outcome.reason());
            assertEquals(List.of(), calls);
        }
    }

    @Test
    void theLastPackedItemShipsTheOrder() {
        Order order = new Order("o1", OrderStatus.PAID);
        new Item("i1", ItemStatus.PACKED, Optional.of(order));
        Item i2 = new Item("i2", ItemStatus.PACKING, Optional.of(order));
        Outcome<Item, ItemStatus, ItemTransition> outcome = items.execute(i2, ItemTransition.PACK);
        assertInstanceOf(Outcome.Applied.class, outcome);
        Outcome.Applied<Item, ItemStatus, ItemTransition> applied =
                (Outcome.Applied<Item, ItemStatus, ItemTransition>) outcome;
        assertEquals(1, applied.reactions().size());
        Reaction.Done done = assertInstanceOf(Reaction.Done.class, applied.reactions().get(0));
        assertEquals(ORDERS, done.key());
        assertInstanceOf(Outcome.Applied.class, done.outcome());
        Outcome.Applied<?, ?, ?> shipped = (Outcome.Applied<?, ?, ?>) done.outcome();
        assertEquals(OrderStatus.SHIPPED, shipped.to());
        assertEquals(OrderTransition.SHIP, shipped.transition());
        assertEquals(OrderStatus.SHIPPED, order.status());
        assertEquals(List.of("Order#o1:PAID-SHIP>SHIPPED@0"), shipOrder.calls);
    }

    @Test
    void notAllPackedYieldsAnIgnoredReaction() {
        Order order = new Order("o1", OrderStatus.PAID);
        new Item("i1", ItemStatus.PENDING, Optional.of(order));
        Item i2 = new Item("i2", ItemStatus.PACKING, Optional.of(order));
        Outcome<Item, ItemStatus, ItemTransition> outcome = items.execute(i2, ItemTransition.PACK);
        assertInstanceOf(Outcome.Applied.class, outcome);
        Outcome.Applied<Item, ItemStatus, ItemTransition> applied =
                (Outcome.Applied<Item, ItemStatus, ItemTransition>) outcome;
        Reaction.Done done = assertInstanceOf(Reaction.Done.class, applied.reactions().get(0));
        assertInstanceOf(Outcome.Ignored.class, done.outcome());
        assertEquals(IgnoreReason.NO_RULE_MATCHED, ((Outcome.Ignored<?, ?, ?>) done.outcome()).reason());
        assertEquals(OrderStatus.PAID, order.status());
    }

    @Test
    void noOwnerOrOwnerOutsideTheWatchedStateMeansNoReaction() {
        Item orphan = new Item("i1", ItemStatus.PACKING, Optional.empty());
        Outcome<Item, ItemStatus, ItemTransition> orphanOutcome = items.execute(orphan, ItemTransition.PACK);
        assertInstanceOf(Outcome.Applied.class, orphanOutcome);
        Outcome.Applied<Item, ItemStatus, ItemTransition> orphanApplied =
                (Outcome.Applied<Item, ItemStatus, ItemTransition>) orphanOutcome;
        assertEquals(List.of(), orphanApplied.reactions());
        Order fresh = new Order("o2", OrderStatus.NEW);
        Item owned = new Item("i2", ItemStatus.PACKING, Optional.of(fresh));
        Outcome<Item, ItemStatus, ItemTransition> ownedOutcome = items.execute(owned, ItemTransition.PACK);
        assertInstanceOf(Outcome.Applied.class, ownedOutcome);
        Outcome.Applied<Item, ItemStatus, ItemTransition> ownedApplied =
                (Outcome.Applied<Item, ItemStatus, ItemTransition>) ownedOutcome;
        assertEquals(List.of(), ownedApplied.reactions());
    }

    @Test
    void oneReactionPerOwnerEvenIfSeveralPeersMove() {
        Order order = new Order("o1", OrderStatus.PAID);
        Item i1 = new Item("i1", ItemStatus.PACKING, Optional.of(order));
        new Item("i2", ItemStatus.PACKING, Optional.of(order));
        packItem.behaviour = (TransitionContext<Item, ItemStatus, ItemTransition> ctx) -> {
            if (ctx.entity() == i1) {
                ctx.cascade(ITEMS, ctx.entity().order().orElseThrow().items().get(1), ItemTransition.PACK);
            }
            return ActionOutcome.ok();
        };
        Outcome<Item, ItemStatus, ItemTransition> outcome = items.execute(i1, ItemTransition.PACK);
        assertInstanceOf(Outcome.Applied.class, outcome);
        Outcome.Applied<Item, ItemStatus, ItemTransition> applied =
                (Outcome.Applied<Item, ItemStatus, ItemTransition>) outcome;
        assertEquals(1, applied.reactions().size());
        assertEquals(OrderStatus.SHIPPED, order.status());
    }

    @Test
    void aFailedReactionIsReportedNotPropagated() {
        shipOrder.behaviour = (TransitionContext<Order, OrderStatus, OrderTransition> ctx) -> {
            throw new IllegalStateException("carrier is down");
        };
        Order order = new Order("o1", OrderStatus.PAID);
        Item i1 = new Item("i1", ItemStatus.PACKING, Optional.of(order));
        Outcome<Item, ItemStatus, ItemTransition> outcome = items.execute(i1, ItemTransition.PACK);
        assertInstanceOf(Outcome.Applied.class, outcome);
        Outcome.Applied<Item, ItemStatus, ItemTransition> applied =
                (Outcome.Applied<Item, ItemStatus, ItemTransition>) outcome;
        Reaction.Aborted aborted = assertInstanceOf(Reaction.Aborted.class, applied.reactions().get(0));
        assertInstanceOf(TransitionAbortedException.class, aborted.cause());
        assertEquals(ItemStatus.PACKED, i1.status());
        assertEquals(OrderStatus.PAID, order.status());
    }

    @Test
    void ownerThatCannotBeReadIsReportedAsAborted() {
        Order order = new Order("o1", null);
        Item i1 = new Item("i1", ItemStatus.PACKING, Optional.of(order));
        Outcome<Item, ItemStatus, ItemTransition> outcome = items.execute(i1, ItemTransition.PACK);
        assertInstanceOf(Outcome.Applied.class, outcome);
        Outcome.Applied<Item, ItemStatus, ItemTransition> applied =
                (Outcome.Applied<Item, ItemStatus, ItemTransition>) outcome;
        assertEquals(1, applied.reactions().size());
        Reaction.Aborted aborted = assertInstanceOf(Reaction.Aborted.class, applied.reactions().get(0));
        assertEquals(ITEMS, aborted.key());
        assertEquals(i1, aborted.entity());
        assertInstanceOf(UninitializedStateException.class, aborted.cause());
    }

    @Test
    void manualReevaluate() {
        Order paid = new Order("o1", OrderStatus.PAID);
        new Item("i1", ItemStatus.PACKED, Optional.of(paid));
        Outcome<Order, OrderStatus, OrderTransition> firstOutcome = orders.reevaluate(paid);
        assertInstanceOf(Outcome.Applied.class, firstOutcome);
        assertEquals(OrderStatus.SHIPPED, paid.status());
        Order fresh = new Order("o2", OrderStatus.NEW);
        Outcome<Order, OrderStatus, OrderTransition> secondOutcome = orders.reevaluate(fresh);
        assertInstanceOf(Outcome.Ignored.class, secondOutcome);
        Outcome.Ignored<Order, OrderStatus, OrderTransition> ignored =
                (Outcome.Ignored<Order, OrderStatus, OrderTransition>) secondOutcome;
        assertEquals(OrderStatus.NEW, ignored.from());
        assertEquals(IgnoreReason.NO_WATCH, ignored.reason());
    }

    @Test
    void reevaluateFromInsideAnActionIsReentrant() {
        packItem.behaviour = (TransitionContext<Item, ItemStatus, ItemTransition> ctx) -> {
            orders.reevaluate(ctx.entity().order().orElseThrow());
            return ActionOutcome.ok();
        };
        Order order = new Order("o1", OrderStatus.PAID);
        Item item = new Item("i1", ItemStatus.PACKING, Optional.of(order));
        TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                () -> items.execute(item, ItemTransition.PACK));
        assertInstanceOf(ReentrantTransitionException.class, error.getCause());
        assertEquals(ItemStatus.PACKING, item.status());
        assertEquals(OrderStatus.PAID, order.status());
    }

    /**
     * A watch's functions cannot start a transition on the thread that runs them, as a guard cannot. A peersOf, an
     * ownerOf or a condition that calls execute is refused with ReentrantTransitionException: the reaction ends
     * aborted, and the doc it tried to move and the observer stay where they were. A reevaluation called directly
     * refuses peersOf and the condition the same way. A failure inside a reevaluation, direct or a reaction, aborts it
     * in RESOLVE with the ReentrantTransitionException as cause; an owner lookup runs before any reevaluation, so its
     * reaction carries the refusal itself.
     */
    @Test
    void aWatchFunctionThatStartsATransitionIsRefusedLikeAGuard() {
        List<String> ends = new ArrayList<>();
        for (WatchFunction function : WatchFunction.values()) {
            for (boolean direct : List.of(false, true)) {
                if (direct && function == WatchFunction.OWNER_OF) {
                    continue;
                }
                ends.add(endOfTheWatchFunctionThatMovesTheBystander(function, direct));
            }
        }
        assertEquals(List.of(
                "PEERS_OF in a reaction: APPLIED with reactions [Aborted TransitionAbortedException caused by"
                        + " ReentrantTransitionException], bystander DRAFT, observer PUBLISHED",
                "PEERS_OF in a direct reevaluation: TransitionAbortedException caused by ReentrantTransitionException,"
                        + " bystander DRAFT, observer PUBLISHED",
                "OWNER_OF in a reaction: APPLIED with reactions [Aborted ReentrantTransitionException],"
                        + " bystander DRAFT, observer PUBLISHED",
                "CONDITION in a reaction: APPLIED with reactions [Aborted TransitionAbortedException caused by"
                        + " ReentrantTransitionException], bystander DRAFT, observer PUBLISHED",
                "CONDITION in a direct reevaluation: TransitionAbortedException caused by ReentrantTransitionException,"
                        + " bystander DRAFT, observer PUBLISHED"),
                ends);
    }

    /** The functions of a watch that an application writes. */
    private enum WatchFunction { PEERS_OF, OWNER_OF, CONDITION }

    /** Runs the call with the watch function {@code function} moving a bystander, and says how it ended. */
    private static String endOfTheWatchFunctionThatMovesTheBystander(WatchFunction function, boolean direct) {
        Doc observer = OBSERVER.doc(PUBLISHED);
        Doc peer = PEER.doc(DRAFT);
        Doc bystander = BYSTANDER.doc(DRAFT);
        AtomicReference<MachineRegistry> registry = new AtomicReference<>();
        Runnable moveBystander = () -> registry.get().of(DOCS).execute(bystander, SUBMIT);
        try (MachineRegistry docs = docsWhoseWatchFunctionRuns(function, observer, peer, moveBystander)) {
            registry.set(docs);
            String end = endOfTheCall(docs, observer, peer, direct);
            return function + (direct ? " in a direct reevaluation: " : " in a reaction: ") + end
                    + ", bystander " + bystander.status() + ", observer " + observer.status();
        }
    }

    /** Docs whose watch function {@code function} runs {@code action}, the others doing nothing special. */
    private static MachineRegistry docsWhoseWatchFunctionRuns(WatchFunction function, Doc observer, Doc peer,
            Runnable action) {
        return docsWatchingThrough(
                (Doc owner) -> {
                    if (function == WatchFunction.PEERS_OF) {
                        action.run();
                    }
                    return List.of(peer);
                },
                (Doc moved) -> {
                    if (function == WatchFunction.OWNER_OF) {
                        action.run();
                    }
                    return moved == peer ? Optional.of(observer) : Optional.<Doc>empty();
                },
                (Doc owner, Collection<? extends Doc> peers, PeerView<Doc, DocStatus, DocTransition> view) -> {
                    if (function == WatchFunction.CONDITION) {
                        action.run();
                    }
                    return true;
                });
    }

    /** The status of the outcome, with its reactions when the peer moved, or the failure the call ended in. */
    private static String endOfTheCall(MachineRegistry docs, Doc observer, Doc peer, boolean direct) {
        String end;
        try {
            Outcome<Doc, DocStatus, DocTransition> outcome = direct
                    ? docs.of(DOCS).reevaluate(observer) : docs.of(DOCS).execute(peer, SUBMIT);
            end = outcome.status().name();
            if (outcome instanceof Outcome.Applied<Doc, DocStatus, DocTransition> applied && !direct) {
                end += " with reactions " + applied.reactions().stream().map(WatchTest::describe).toList();
            }
        } catch (StateMachineException thrown) {
            end = withCause(thrown);
        }
        return end;
    }

    /**
     * A condition that reevaluates its own owner is refused instead of recursing. Every reevaluation it started
     * would begin at chain 0 again, so maxWatchChain could not bound that recursion.
     */
    @Test
    void aConditionThatReevaluatesItsOwnerIsRefusedRatherThanRecursing() {
        Doc observer = OBSERVER.doc(PUBLISHED);
        AtomicReference<MachineRegistry> registry = new AtomicReference<>();
        try (MachineRegistry docs = docsWatchingThrough((Doc owner) -> List.of(), (Doc moved) -> Optional.<Doc>empty(),
                (Doc owner, Collection<? extends Doc> peers, PeerView<Doc, DocStatus, DocTransition> view) -> {
                    registry.get().of(DOCS).reevaluate(owner);
                    return true;
                })) {
            registry.set(docs);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> docs.of(DOCS).reevaluate(observer));
            assertInstanceOf(ReentrantTransitionException.class, error.getCause());
            assertEquals(CallPhase.RESOLVE, error.phase());
            assertEquals(PUBLISHED, observer.status());
        }
    }

    /**
     * A watch lookup that returns null instead of an Optional or a collection breaks its contract, and is refused with
     * a NullPointerException saying it returned null before anything reads its answer. An ownerOf, which the commit
     * runs before any reevaluation, is the cause of the reaction's abort itself. A peersOf ends the reevaluation in
     * RESOLVE with that refusal as cause, before any condition runs, in a reaction as in a direct reevaluation.
     */
    @Test
    void aWatchLookupThatReturnsNullIsRefusedAsReturningNull() {
        List<Doc> conditions = new ArrayList<>();
        WatchCondition<Doc, Doc, DocStatus, DocTransition> condition =
                (Doc owner, Collection<? extends Doc> peers, PeerView<Doc, DocStatus, DocTransition> view) -> {
                    conditions.add(owner);
                    return true;
                };
        Doc moved = MOVED.doc(DRAFT);
        try (MachineRegistry docs = docsWatchingThrough((Doc owner) -> List.of(moved), (Doc peer) -> null,
                condition)) {
            Outcome.Applied<?, ?, ?> applied = assertInstanceOf(Outcome.Applied.class,
                    docs.of(DOCS).execute(moved, SUBMIT));
            assertEquals(1, applied.reactions().size());
            Reaction.Aborted aborted = assertInstanceOf(Reaction.Aborted.class, applied.reactions().get(0));
            assertEquals(DOCS, aborted.key());
            assertSame(moved, aborted.entity());
            NullPointerException refusal = assertInstanceOf(NullPointerException.class, aborted.cause());
            assertEquals("the ownerOf of " + DOCS + ".PUBLISHED returned null", refusal.getMessage());
        }
        Doc observer = OBSERVER.doc(PUBLISHED);
        Doc peer = PEER.doc(DRAFT);
        try (MachineRegistry docs = docsWatchingThrough((Doc owner) -> null,
                (Doc changed) -> changed == peer ? Optional.of(observer) : Optional.<Doc>empty(), condition)) {
            Outcome.Applied<?, ?, ?> applied = assertInstanceOf(Outcome.Applied.class,
                    docs.of(DOCS).execute(peer, SUBMIT));
            assertEquals(1, applied.reactions().size());
            Reaction.Aborted aborted = assertInstanceOf(Reaction.Aborted.class, applied.reactions().get(0));
            assertEquals(DOCS, aborted.key());
            assertSame(observer, aborted.entity());
            TransitionAbortedException reaction = assertInstanceOf(TransitionAbortedException.class, aborted.cause());
            TransitionAbortedException direct = assertThrows(TransitionAbortedException.class,
                    () -> docs.of(DOCS).reevaluate(observer));
            for (TransitionAbortedException error : List.of(reaction, direct)) {
                assertEquals(CallPhase.RESOLVE, error.phase());
                NullPointerException refusal = assertInstanceOf(NullPointerException.class, error.getCause());
                assertEquals("the peersOf of " + DOCS + ".PUBLISHED returned null", refusal.getMessage());
            }
        }
        assertEquals(List.of(), conditions);
        assertEquals(PUBLISHED, observer.status());
    }

    @Test
    void registryRejectsAWatchOnAnUnregisteredPeer() {
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> MachineRegistry.builder()
                .add(StateMachines.from(OrderGraphs.order(
                                (TransitionContext<Order, OrderStatus, OrderTransition> ctx) ->
                                        CompletableFuture.completedFuture(ActionOutcome.ok()),
                                shipOrder, cancelOrder, retryBudget, allPacked))
                        .state(Order::status, Order::setStatus).identity(Order::id).asyncTimeout(Duration.ofSeconds(5)))
                .build());
        assertTrue(error.getMessage().contains("Item/ItemStatus"));
    }

    @Test
    void reactionChainIsBounded() {
        GraphDefinition<Doc, DocStatus, DocTransition> pingPong = docStates().allowsCycle(REVIEW)
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(SEND_BACK, REVIEW, DRAFT).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .watch(DRAFT, DOCS, (Doc d) -> List.of(d), (Doc d) -> Optional.of(d))
                    .when(ALWAYS, (Doc d, Collection<? extends Doc> peers,
                            PeerView<Doc, DocStatus, DocTransition> view) -> true)
                        .execute(SUBMIT)
                    .endWatch()
                .watch(REVIEW, DOCS, (Doc d) -> List.of(d), (Doc d) -> Optional.of(d))
                    .when(ALWAYS, (Doc d, Collection<? extends Doc> peers,
                            PeerView<Doc, DocStatus, DocTransition> view) -> true)
                        .execute(SEND_BACK)
                    .endWatch()
                .build();
        MachineRegistry docs = MachineRegistry.builder()
                .add(StateMachines.from(pingPong).state(Doc::status, Doc::setStatus).identity(Doc::id))
                .maxWatchChain(2)
                .build();
        Doc doc = new Doc("d1", DRAFT);
        Outcome<Doc, DocStatus, DocTransition> rootOutcome = docs.of(DOCS).execute(doc, SUBMIT);
        assertInstanceOf(Outcome.Applied.class, rootOutcome);
        Outcome.Applied<Doc, DocStatus, DocTransition> root =
                (Outcome.Applied<Doc, DocStatus, DocTransition>) rootOutcome;
        Reaction.Done first = assertInstanceOf(Reaction.Done.class, root.reactions().get(0));
        assertInstanceOf(Outcome.Applied.class, first.outcome());
        Outcome.Applied<?, ?, ?> firstOutcome = (Outcome.Applied<?, ?, ?>) first.outcome();
        Reaction.Done second = assertInstanceOf(Reaction.Done.class, firstOutcome.reactions().get(0));
        assertInstanceOf(Outcome.Applied.class, second.outcome());
        Outcome.Applied<?, ?, ?> secondOutcome = (Outcome.Applied<?, ?, ?>) second.outcome();
        Reaction.Aborted third = assertInstanceOf(Reaction.Aborted.class, secondOutcome.reactions().get(0));
        assertInstanceOf(WatchChainExceededException.class, third.cause());
        assertEquals(REVIEW, doc.status());
    }

    /**
     * A round trip that ends where it started moves nothing: its hops are recorded, their hooks run and the
     * setter still writes, but no watcher is notified. The move that follows is a real one and does notify,
     * which is what proves the fixture was wired to react.
     */
    @Test
    void aNetZeroRoundTripKeepsItsHopsAndNotifiesNoWatch() {
        Doc observer = OBSERVER.doc(PUBLISHED);
        Probe<Doc, DocStatus, DocTransition> onSubmit = new Probe<>();
        try (MachineRegistry docs = docsWatching(observer, PEER, onSubmit)) {
            Doc peer = PEER.doc(DRAFT);
            Doc root = ROOT.doc(DRAFT);
            onSubmit.behaviour = (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                if (ctx.entity() == root) {
                    ctx.cascade(DOCS, peer, SUBMIT);
                    ctx.cascade(DOCS, peer, SEND_BACK);
                }
                return ActionOutcome.ok();
            };
            Outcome<Doc, DocStatus, DocTransition> outcome = docs.of(DOCS).execute(root, SUBMIT);
            assertInstanceOf(Outcome.Applied.class, outcome);
            Outcome.Applied<Doc, DocStatus, DocTransition> applied =
                    (Outcome.Applied<Doc, DocStatus, DocTransition>) outcome;
            assertEquals(List.of(), applied.reactions());
            assertEquals(3, applied.records().size());
            assertEquals(List.of(new HookRun(ON_REVIEW, root), new HookRun(ON_REVIEW, peer),
                    new HookRun(ON_DRAFT, peer)), hooks);
            assertEquals(List.of(new Write(root, REVIEW), new Write(peer, DRAFT)), writes);
            assertEquals(DRAFT, peer.status());
            assertEquals(PUBLISHED, observer.status());

            hooks.clear();
            writes.clear();
            Outcome<Doc, DocStatus, DocTransition> second = docs.of(DOCS).execute(peer, SUBMIT);
            assertInstanceOf(Outcome.Applied.class, second);
            Outcome.Applied<Doc, DocStatus, DocTransition> moved =
                    (Outcome.Applied<Doc, DocStatus, DocTransition>) second;
            assertEquals(1, moved.reactions().size());
            assertEquals(ARCHIVED, observer.status());
        }
    }

    /** A self-loop commits like any other edge and, moving nothing either, notifies no watch. */
    @Test
    void anAppliedSelfLoopNotifiesNoWatch() {
        Doc observer = OBSERVER.doc(PUBLISHED);
        Probe<Doc, DocStatus, DocTransition> onSubmit = new Probe<>();
        try (MachineRegistry docs = docsWatching(observer, PEER, onSubmit)) {
            Doc peer = PEER.doc(REVIEW);
            Outcome<Doc, DocStatus, DocTransition> outcome = docs.of(DOCS).execute(peer, RETOUCH);
            assertInstanceOf(Outcome.Applied.class, outcome);
            Outcome.Applied<Doc, DocStatus, DocTransition> applied =
                    (Outcome.Applied<Doc, DocStatus, DocTransition>) outcome;
            assertEquals(List.of(), applied.reactions());
            assertEquals(1, applied.records().size());
            assertEquals(List.of(new HookRun(ON_RETOUCH, peer)), hooks);
            assertEquals(List.of(new Write(peer, REVIEW)), writes);
            assertEquals(REVIEW, peer.status());
            assertEquals(PUBLISHED, observer.status());

            Outcome.Applied<?, ?, ?> moved = assertInstanceOf(Outcome.Applied.class,
                    docs.of(DOCS).execute(peer, PUBLISH));
            assertEquals(1, moved.reactions().size());
            assertEquals(PUBLISHED, peer.status());
            assertEquals(ARCHIVED, observer.status());
        }
    }

    /** Hooks precede watches: one that throws leaves the state written and no watcher notified. */
    @Test
    void aHookThatThrowsCommitsTheStateAndNotifiesNoWatch() {
        Doc observer = OBSERVER.doc(PUBLISHED);
        Probe<Doc, DocStatus, DocTransition> onSubmit = new Probe<>();
        try (MachineRegistry docs = docsWatching(observer, PEER, onSubmit)) {
            Doc peer = PEER.doc(DRAFT);
            failingHook = Optional.of(ON_REVIEW);
            AfterCommitException error = assertThrows(AfterCommitException.class,
                    () -> docs.of(DOCS).execute(peer, SUBMIT));
            assertEquals(ON_REVIEW, error.hook());
            assertEquals(List.of(new HookRun(ON_REVIEW, peer)), hooks);
            assertEquals(List.of(new Write(peer, REVIEW)), writes);
            assertEquals(REVIEW, peer.status());
            assertEquals(PUBLISHED, observer.status());
        }
    }

    /** A root that commits nothing notifies nothing: no setter, no hook and no watch behind a rejection. */
    @Test
    void aRootThatCommitsNothingNotifiesNoWatch() {
        Doc observer = OBSERVER.doc(PUBLISHED);
        Probe<Doc, DocStatus, DocTransition> onSubmit = new Probe<>();
        try (MachineRegistry docs = docsWatching(observer, PEER, onSubmit)) {
            Doc peer = PEER.doc(DRAFT);
            assertInstanceOf(Outcome.Rejected.class, docs.of(DOCS).execute(peer, ARCHIVE));
            assertEquals(List.of(), writes);
            assertEquals(List.of(), hooks);
            assertEquals(DRAFT, peer.status());
            assertEquals(PUBLISHED, observer.status());
        }
    }

    /** The reaction commits in its own root: what it moves never joins the records of the root that triggered it. */
    @Test
    void aReactionCommitsInItsOwnRootAndNotInTheTriggeringSummary() {
        Order order = new Order("o1", OrderStatus.PAID);
        Item i1 = new Item("i1", ItemStatus.PACKING, Optional.of(order));
        Outcome<Item, ItemStatus, ItemTransition> outcome = items.execute(i1, ItemTransition.PACK);
        assertInstanceOf(Outcome.Applied.class, outcome);
        Outcome.Applied<Item, ItemStatus, ItemTransition> applied =
                (Outcome.Applied<Item, ItemStatus, ItemTransition>) outcome;
        assertEquals(List.of(ITEMS), keysOf(applied.records()));
        assertEquals(1, applied.reactions().size());
        Reaction.Done done = assertInstanceOf(Reaction.Done.class, applied.reactions().get(0));
        Outcome.Applied<?, ?, ?> shipped = (Outcome.Applied<?, ?, ?>) done.outcome();
        assertEquals(List.of(ORDERS), keysOf(shipped.records()));
        assertEquals(List.of(), shipped.reactions());
        assertEquals(OrderStatus.SHIPPED, order.status());
        assertEquals(ItemStatus.PACKED, i1.status());
    }

    @Test
    void watchRootsHaveNoInput() {
        Object input = new Object();
        shipOrder.behaviour = (TransitionContext<Order, OrderStatus, OrderTransition> ctx) -> {
            assertTrue(ctx.input().isEmpty());
            return ActionOutcome.ok();
        };
        Order automatic = new Order("automatic", OrderStatus.PAID);
        Item child = new Item(CHILD.id(), ItemStatus.PACKING, Optional.of(automatic));
        packItem.behaviour = (TransitionContext<Item, ItemStatus, ItemTransition> ctx) -> {
            assertSame(input, ctx.input().orElseThrow());
            return ActionOutcome.ok();
        };
        items.execute(child, ItemTransition.PACK, input);
        assertEquals(OrderStatus.SHIPPED, automatic.status());
        Order manual = new Order("manual", OrderStatus.PAID);
        new Item("packed", ItemStatus.PACKED, Optional.of(manual));
        assertInstanceOf(Outcome.Applied.class, orders.reevaluate(manual));
        assertEquals(2, shipOrder.calls.size());
    }
}
