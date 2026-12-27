package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocGraphs.docStates;
import static io.github.graphmaquina.fixtures.DocGraphs.docs;
import static io.github.graphmaquina.fixtures.DocMachines.registry;
import static io.github.graphmaquina.fixtures.DocParts.ALWAYS;
import static io.github.graphmaquina.fixtures.DocParts.ARCHIVE_ACTION;
import static io.github.graphmaquina.fixtures.DocParts.BROKEN;
import static io.github.graphmaquina.fixtures.DocParts.COLLECT_ACTION;
import static io.github.graphmaquina.fixtures.DocParts.FIRST_HOOK;
import static io.github.graphmaquina.fixtures.DocParts.PERSIST_HOOK;
import static io.github.graphmaquina.fixtures.DocParts.PUBLISH_ACTION;
import static io.github.graphmaquina.fixtures.DocParts.READY_GUARD;
import static io.github.graphmaquina.fixtures.DocParts.REVIEW_ACTION;
import static io.github.graphmaquina.fixtures.DocParts.SECOND_HOOK;
import static io.github.graphmaquina.fixtures.DocStatus.ARCHIVED;
import static io.github.graphmaquina.fixtures.DocStatus.DRAFT;
import static io.github.graphmaquina.fixtures.DocStatus.PUBLISHED;
import static io.github.graphmaquina.fixtures.DocStatus.REVIEW;
import static io.github.graphmaquina.fixtures.DocTransition.ARCHIVE;
import static io.github.graphmaquina.fixtures.DocTransition.DISCARD;
import static io.github.graphmaquina.fixtures.DocTransition.PUBLISH;
import static io.github.graphmaquina.fixtures.DocTransition.SEND_BACK;
import static io.github.graphmaquina.fixtures.DocTransition.SUBMIT;
import static io.github.graphmaquina.fixtures.FlowSamples.BATCH;
import static io.github.graphmaquina.fixtures.FlowSamples.BATCH_ID;
import static io.github.graphmaquina.fixtures.FlowSamples.COUNT;
import static io.github.graphmaquina.fixtures.FlowSamples.NOTE_TEXT;
import static io.github.graphmaquina.fixtures.FlowSamples.RESERVED;
import static io.github.graphmaquina.fixtures.FlowSamples.SECOND_BATCH;
import static io.github.graphmaquina.fixtures.Keys.DOCS;
import static io.github.graphmaquina.fixtures.SharedTexts.CLOSED;
import static io.github.graphmaquina.fixtures.SharedTexts.REVIEWER_UNAVAILABLE;
import static io.github.graphmaquina.runtime.FlowKeys.CHILD;
import static io.github.graphmaquina.runtime.FlowKeys.CHILD_TEXT;
import static io.github.graphmaquina.runtime.FlowKeys.LINES;
import static io.github.graphmaquina.runtime.FlowKeys.NOTE;
import static io.github.graphmaquina.runtime.FlowKeys.PARENT;
import static io.github.graphmaquina.runtime.FlowKeys.PARENT_TEXT;
import static io.github.graphmaquina.runtime.FlowKeys.RECOVERED;
import static io.github.graphmaquina.runtime.FlowKeys.RECOVERED_TEXT;
import static io.github.graphmaquina.runtime.GivenReasons.CONDITION_BROKEN;
import static io.github.graphmaquina.runtime.GivenReasons.INVARIANT_BROKEN;
import static io.github.graphmaquina.runtime.GivenReasons.NOTHING_TO_REVIEW;
import static io.github.graphmaquina.runtime.GivenReasons.NO_REVIEWER;
import static io.github.graphmaquina.runtime.GivenReasons.PERSISTENCE_UNAVAILABLE;
import static io.github.graphmaquina.runtime.GivenReasons.UNREADABLE;
import static io.github.graphmaquina.runtime.Role.OTHER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CallFailure;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.CascadePolicy;
import io.github.graphmaquina.api.CommitContext;
import io.github.graphmaquina.api.FlowContext;
import io.github.graphmaquina.api.FlowKey;
import io.github.graphmaquina.api.FlowView;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.MachineCall;
import io.github.graphmaquina.api.MachineObserver;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.PeerView;
import io.github.graphmaquina.api.Reaction;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.AfterCommitException;
import io.github.graphmaquina.error.CallFailedException;
import io.github.graphmaquina.error.CascadeException;
import io.github.graphmaquina.error.CommitFailedException;
import io.github.graphmaquina.error.StaleContextException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.error.UnhandledFailureException;
import io.github.graphmaquina.error.WatchChainExceededException;
import io.github.graphmaquina.fixtures.Doc;
import io.github.graphmaquina.fixtures.DocStatus;
import io.github.graphmaquina.fixtures.DocTransition;
import io.github.graphmaquina.fixtures.Fatal;
import io.github.graphmaquina.internal.FrozenFlow;
import io.github.graphmaquina.name.GuardName;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/**
 * Spec R15 and R16: the root call freezes its flow after its hooks and its watch reactions and hands it out, in the
 * outcome it returns or in the failure it throws. The frozen flow holds the root entity and the values present then.
 * These machines record no trail, so reading never creates the flow, only a write does, and a call that wrote nothing
 * hands out {@link FlowView#empty()} (spec R11.1 and D18), and so do a cascade's outcome and an ignored one; a call
 * that records its trail, which {@code TrailTest} covers, creates its flow when it starts. Each watch reaction hands
 * out its own flow, a failure of another call keeps its own, a reevaluation that fails before it runs an edge carries
 * the empty flow, here without a trail (spec D11), and an Error carries none. The handed-out view is read from any
 * thread, and nothing reaches the live flow once the call returned.
 */
class FlowDeliveryTest {

    private static StateMachine<Doc, DocStatus, DocTransition> standalone(
            GraphDefinition<Doc, DocStatus, DocTransition> graph) {
        return StateMachines.from(graph).state(Doc::status, Doc::setStatus).asyncTimeout(Duration.ofSeconds(5))
                .build();
    }

    /** A frozen flow of {@code entity} with these keys and values, in this order. */
    private static FlowView frozen(Object entity, Object... keysAndValues) {
        Map<FlowKey<?>, Object> values = new LinkedHashMap<>();
        for (int index = 0; index < keysAndValues.length; index += 2) {
            values.put((FlowKey<?>) keysAndValues[index], keysAndValues[index + 1]);
        }
        return new FrozenFlow(Optional.of(entity), values);
    }

    /**
     * An applied outcome hands out the flow as the hooks left it: the root entity, the values the action put, each
     * the very object it put, and the hook's writes. It compares by value, so the outcome equals one built with an
     * equal flow (spec D6).
     */
    @Test
    void anAppliedOutcomeHandsOutTheFlowAsTheHooksLeftIt() {
        Doc doc = new Doc("1", DRAFT);
        List<String> lines = new ArrayList<>(List.of(RESERVED));
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(BATCH, BATCH_ID);
                            ctx.flow().put(LINES, lines);
                            ctx.flow().put(COUNT, 1);
                            return ActionOutcome.ok();
                        })
                        .afterCommitWith(PERSIST_HOOK,
                                (Doc committed, CommitContext<DocStatus, DocTransition> commit) -> {
                                    commit.flow().remove(COUNT);
                                    commit.flow().put(NOTE, NOTE_TEXT);
                                }));
        Outcome<Doc, DocStatus, DocTransition> outcome;
        try (MachineRegistry registry = registry(graph)) {
            outcome = registry.of(DOCS).execute(doc, SUBMIT);
        }
        Outcome.Applied<?, ?, ?> applied = assertInstanceOf(Outcome.Applied.class, outcome);
        FlowView flow = outcome.flow();
        assertEquals(List.of(BATCH, LINES, NOTE), List.copyOf(flow.keys()));
        assertEquals(Optional.of(BATCH_ID), flow.get(BATCH));
        assertSame(lines, flow.get(LINES).orElseThrow());
        assertEquals(Optional.empty(), flow.get(COUNT));
        assertSame(doc, flow.entity().orElseThrow());
        assertSame(flow, applied.flow());
        FlowView expected = frozen(doc, BATCH, BATCH_ID, LINES, lines, NOTE, NOTE_TEXT);
        assertEquals(expected, flow);
        assertEquals(new Outcome.Applied<>(doc, DRAFT, SUBMIT, REVIEW, outcome.records(), outcome.reactions(),
                outcome.starts(), expected, List.of()), outcome);
        assertNotEquals(new Outcome.Applied<>(doc, DRAFT, SUBMIT, REVIEW, outcome.records(), outcome.reactions(),
                outcome.starts()), outcome);
    }

    /** A failed outcome holds the recovery action's writes and none of the failed action's, which its route dropped. */
    @Test
    void aFailedOutcomeHandsOutTheRecoveryWritesAndNoneOfTheFailedAction() {
        Doc doc = new Doc("1", DRAFT);
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(PARENT, PARENT_TEXT);
                            return ActionOutcome.failed(NO_REVIEWER);
                        })
                        .onFailure(DISCARD),
                (TransitionBuilder<Doc, DocStatus, DocTransition> discard) -> discard.action(ARCHIVE_ACTION,
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(RECOVERED, RECOVERED_TEXT);
                            return ActionOutcome.ok();
                        }));
        Outcome<Doc, DocStatus, DocTransition> outcome;
        try (MachineRegistry registry = registry(graph)) {
            outcome = registry.of(DOCS).execute(doc, SUBMIT);
        }
        assertInstanceOf(Outcome.Failed.class, outcome);
        assertEquals(frozen(doc, RECOVERED, RECOVERED_TEXT), outcome.flow());
    }

    /**
     * A rejected outcome is the empty flow whatever its guards read: reading creates no flow, and a guard cannot
     * write. Two otherwise identical rejections are equal, with the same hash code, whether or not a guard read.
     */
    @Test
    void aRejectedOutcomeHandsOutTheEmptyFlowWhateverItsGuardsRead() {
        Doc doc = new Doc("1", DRAFT);
        List<Object> read = new ArrayList<>();
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.guard(READY_GUARD,
                        (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                            read.add(ctx.flow().get(BATCH));
                            read.add(ctx.flow().keys());
                            read.add(ctx.flow().entity(Doc.class).orElseThrow());
                            return GuardResult.reject(NOTHING_TO_REVIEW);
                        }),
                (TransitionBuilder<Doc, DocStatus, DocTransition> discard) -> discard.guard(new GuardName("Closed"),
                        (GuardContext<Doc, DocStatus, DocTransition> ctx) -> GuardResult.reject(CLOSED)));
        try (MachineRegistry registry = registry(graph)) {
            StateMachine<Doc, DocStatus, DocTransition> machine = registry.of(DOCS);
            Outcome<Doc, DocStatus, DocTransition> first = machine.execute(doc, SUBMIT);
            Outcome<Doc, DocStatus, DocTransition> second = machine.execute(doc, SUBMIT);
            assertEquals(RejectionKind.GUARD, first.asRejected().orElseThrow().kind());
            assertSame(FlowView.empty(), first.flow());
            assertEquals(first, second);
            assertEquals(first.hashCode(), second.hashCode());
            assertEquals(new Outcome.Rejected<>(doc, DRAFT, SUBMIT, "nothing to review", RejectionKind.GUARD,
                    Optional.of(READY_GUARD)), first);
            Outcome<Doc, DocStatus, DocTransition> unread = machine.execute(doc, DISCARD);
            assertEquals(RejectionKind.GUARD, unread.asRejected().orElseThrow().kind());
            assertSame(FlowView.empty(), unread.flow());
            Outcome<Doc, DocStatus, DocTransition> noEdge = machine.execute(doc, PUBLISH);
            assertEquals(RejectionKind.NO_TRANSITION, noEdge.asRejected().orElseThrow().kind());
            assertSame(FlowView.empty(), noEdge.flow());
        }
        assertEquals(List.of(Optional.empty(), Set.of(), doc, Optional.empty(), Set.of(), doc), read);
    }

    @Test
    void anIgnoredOutcomeHandsOutTheEmptyFlow() {
        Doc doc = new Doc("1", DRAFT);
        try (MachineRegistry registry = registry(docs(UnaryOperator.identity()))) {
            Outcome<Doc, DocStatus, DocTransition> outcome = registry.of(DOCS).reevaluate(doc);
            assertInstanceOf(Outcome.Ignored.class, outcome);
            assertSame(FlowView.empty(), outcome.flow());
        }
    }

    /**
     * Spec R11.1 and D18: reading never creates the flow. A call whose guard, action and hook only read it, the
     * values, the keys and the entity, hands out the empty view, without the entity, which {@code entity()} of the
     * outcome holds; the outcome stays equal to one built without a flow. A call that fails after its action only read
     * the flow carries the empty view too.
     */
    @Test
    void aCallThatWritesNothingHandsOutTheEmptyFlow() {
        Doc doc = new Doc("1", DRAFT);
        Doc failing = new Doc("2", DRAFT);
        List<Object> read = new ArrayList<>();
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .guard(READY_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                            read.add(ctx.flow().keys());
                            return GuardResult.pass();
                        })
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            read.add(ctx.flow().get(BATCH));
                            read.add(ctx.flow().keys());
                            read.add(ctx.flow().entity().orElseThrow());
                            if (ctx.entity() == failing) {
                                throw new IllegalStateException(REVIEWER_UNAVAILABLE);
                            }
                            return ActionOutcome.ok();
                        })
                        .afterCommitWith(PERSIST_HOOK,
                                (Doc committed, CommitContext<DocStatus, DocTransition> commit) -> {
                                    read.add(commit.flow().get(NOTE));
                                    read.add(commit.flow().keys());
                                    read.add(commit.flow().entity().orElseThrow());
                                }));
        Outcome<Doc, DocStatus, DocTransition> outcome;
        TransitionAbortedException error;
        try (MachineRegistry registry = registry(graph)) {
            outcome = registry.of(DOCS).execute(doc, SUBMIT);
            error = assertThrows(TransitionAbortedException.class, () -> registry.of(DOCS).execute(failing, SUBMIT));
        }
        assertEquals(List.of(Set.of(), Optional.empty(), Set.of(), doc, Optional.empty(), Set.of(), doc,
                Set.of(), Optional.empty(), Set.of(), failing), read);
        assertSame(FlowView.empty(), outcome.flow());
        assertEquals(Optional.empty(), outcome.flow().entity());
        assertSame(doc, outcome.entity());
        assertEquals(new Outcome.Applied<>(doc, DRAFT, SUBMIT, REVIEW, outcome.records(), outcome.reactions(),
                outcome.starts()), outcome);
        assertSame(FlowView.empty(), error.flow());
    }

    /**
     * Only a write creates the flow. An action's reads see nothing until it writes, and the outcome holds the root
     * entity once a write created the flow, even when that write was a remove of a key nothing held.
     */
    @Test
    void onlyTheFirstWriteCreatesTheFlow() {
        Doc doc = new Doc("2", DRAFT);
        Doc removing = new Doc("3", DRAFT);
        List<Object> seen = new ArrayList<>();
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            seen.add(ctx.flow().keys());
                            if (ctx.entity() == removing) {
                                ctx.flow().remove(BATCH);
                            } else {
                                ctx.flow().put(BATCH, SECOND_BATCH);
                            }
                            seen.add(ctx.flow().keys());
                            return ActionOutcome.ok();
                        }));
        Outcome<Doc, DocStatus, DocTransition> written;
        Outcome<Doc, DocStatus, DocTransition> removed;
        try (MachineRegistry registry = registry(graph)) {
            written = registry.of(DOCS).execute(doc, SUBMIT);
            removed = registry.of(DOCS).execute(removing, SUBMIT);
        }
        assertEquals(List.of(Set.of(), Set.of(BATCH), Set.of(), Set.of()), seen);
        assertEquals(frozen(doc, BATCH, SECOND_BATCH), written.flow());
        assertEquals(frozen(removing), removed.flow());
        assertNotEquals(FlowView.empty(), removed.flow());
    }

    /** A hook may create the flow after the commit, when no step did: the outcome hands out what the hook wrote. */
    @Test
    void aFlowThatOnlyAHookCreatedIsHandedOut() {
        Doc doc = new Doc("1", DRAFT);
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .afterCommitWith(PERSIST_HOOK,
                                (Doc committed, CommitContext<DocStatus, DocTransition> commit) ->
                                        commit.flow().put(NOTE, NOTE_TEXT)));
        Outcome<Doc, DocStatus, DocTransition> outcome;
        try (MachineRegistry registry = registry(graph)) {
            outcome = registry.of(DOCS).execute(doc, SUBMIT);
        }
        assertEquals(frozen(doc, NOTE, NOTE_TEXT), outcome.flow());
    }

    /** Spec R7.3: the outcome a cascade returns carries the empty flow; the flow belongs to the root call. */
    @Test
    void aCascadesOutcomeCarriesTheEmptyFlow() {
        Doc parent = new Doc("1", DRAFT);
        Doc child = new Doc("2", DRAFT);
        AtomicReference<Optional<Outcome<Doc, DocStatus, DocTransition>>> cascaded =
                new AtomicReference<>(Optional.empty());
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(CHILD, CHILD_TEXT);
                            return ActionOutcome.ok();
                        }),
                (TransitionBuilder<Doc, DocStatus, DocTransition> discard) -> discard
                        .action(COLLECT_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(PARENT, PARENT_TEXT);
                            cascaded.set(Optional.of(ctx.cascade(DOCS, child, SUBMIT)));
                            return ActionOutcome.ok();
                        }));
        Outcome<Doc, DocStatus, DocTransition> outcome;
        try (MachineRegistry registry = registry(graph)) {
            outcome = registry.of(DOCS).execute(parent, DISCARD);
        }
        assertInstanceOf(Outcome.Applied.class, cascaded.get().orElseThrow());
        assertSame(FlowView.empty(), cascaded.get().orElseThrow().flow());
        assertEquals(frozen(parent, PARENT, PARENT_TEXT, CHILD, CHILD_TEXT), outcome.flow());
    }

    /**
     * Spec R16.3: each watch reaction is a root call with a flow of its own. Its action does not see what the
     * triggering call put, and its outcome, in {@code Reaction.Done}, hands out its own flow; the triggering call's
     * flow holds nothing the reaction wrote.
     */
    @Test
    void eachReactionHandsOutItsOwnFlow() {
        Doc doc = new Doc("1", DRAFT);
        List<Object> seen = new ArrayList<>();
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docStates()
                .transition(SUBMIT, DRAFT, REVIEW)
                    .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                        ctx.flow().put(BATCH, "root");
                        return ActionOutcome.ok();
                    })
                    .endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED)
                    .action(PUBLISH_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                        seen.add(ctx.flow().get(BATCH));
                        ctx.flow().put(NOTE, "reaction");
                        return ActionOutcome.ok();
                    })
                    .endTransition()
                .transition(DISCARD, DRAFT, ARCHIVED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .watch(REVIEW, DOCS, (Doc owner) -> List.of(owner), (Doc moved) -> Optional.of(moved))
                    .when(ALWAYS, (Doc owner, Collection<? extends Doc> peers,
                            PeerView<Doc, DocStatus, DocTransition> view) -> true).execute(PUBLISH)
                    .endWatch()
                .build();
        Outcome<Doc, DocStatus, DocTransition> outcome;
        try (MachineRegistry registry = registry(graph)) {
            outcome = registry.of(DOCS).execute(doc, SUBMIT);
        }
        assertEquals(List.of(Optional.empty()), seen);
        assertEquals(PUBLISHED, doc.status());
        assertEquals(frozen(doc, BATCH, "root"), outcome.flow());
        Reaction.Done done = assertInstanceOf(Reaction.Done.class, outcome.reactions().get(0));
        assertEquals(frozen(doc, NOTE, "reaction"), done.outcome().flow());
    }

    /**
     * The abort of a throwable that no type of the edge declares undoes nothing of the flow: the failure holds what
     * the action put before it threw, with the root entity.
     */
    @Test
    void anAbortHandsOutTheValuesPresentWhenTheCallFailed() {
        Doc doc = new Doc("1", DRAFT);
        StateMachine<Doc, DocStatus, DocTransition> machine = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(BATCH, BATCH_ID);
                            throw new IllegalStateException(REVIEWER_UNAVAILABLE);
                        })));
        TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                () -> machine.execute(doc, SUBMIT));
        assertEquals(CallPhase.ACTION, error.phase());
        assertEquals(frozen(doc, BATCH, BATCH_ID), error.flow());
    }

    /**
     * The abort of a cascaded step poisons the call, which throws it once the parent's action returned: the failure
     * holds the parent's write and the cascaded action's, since an abort rolls nothing back.
     */
    @Test
    void aNestedAbortHandsOutTheWritesOfEveryStepUpToIt() {
        Doc parent = new Doc("1", DRAFT);
        Doc child = new Doc("2", DRAFT);
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(CHILD, CHILD_TEXT);
                            throw new IllegalStateException(REVIEWER_UNAVAILABLE);
                        }),
                (TransitionBuilder<Doc, DocStatus, DocTransition> discard) -> discard
                        .action(COLLECT_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(PARENT, PARENT_TEXT);
                            try {
                                ctx.cascade(DOCS, child, SUBMIT);
                            } catch (TransitionAbortedException swallowed) {
                                ctx.flow().put(NOTE, "swallowed");
                            }
                            return ActionOutcome.ok();
                        }));
        TransitionAbortedException error;
        try (MachineRegistry registry = registry(graph)) {
            error = assertThrows(TransitionAbortedException.class, () -> registry.of(DOCS).execute(parent, DISCARD));
        }
        assertSame(child, error.entity());
        assertEquals(frozen(parent, PARENT, PARENT_TEXT, CHILD, CHILD_TEXT, NOTE, "swallowed"), error.flow());
    }

    /**
     * A failure the edge expects, returned or thrown as a type it declares, rolls its step back before the engine finds
     * that no route takes it: the UnhandledFailureException the call throws lacks the writes of that step and of the
     * steps it cascaded to, and keeps what earlier steps wrote. The flow exists, so it holds the root entity.
     */
    @Test
    void anUnhandledFailureHandsOutTheFlowWithoutTheWritesOfItsStep() {
        Doc doc = new Doc("1", DRAFT);
        StateMachine<Doc, DocStatus, DocTransition> machine = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(BATCH, BATCH_ID);
                            return ActionOutcome.failed(NO_REVIEWER);
                        })));
        UnhandledFailureException root = assertThrows(UnhandledFailureException.class,
                () -> machine.execute(doc, SUBMIT));
        assertEquals(frozen(doc), root.flow());

        Doc declared = new Doc("4", DRAFT);
        StateMachine<Doc, DocStatus, DocTransition> throwing = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(BATCH, "b-4");
                            throw new IllegalStateException(REVIEWER_UNAVAILABLE);
                        })
                        .failsOn(IllegalStateException.class)));
        UnhandledFailureException thrown = assertThrows(UnhandledFailureException.class,
                () -> throwing.execute(declared, SUBMIT));
        assertEquals(frozen(declared), thrown.flow());

        Doc parent = new Doc("2", DRAFT);
        Doc child = new Doc("3", DRAFT);
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(CHILD, CHILD_TEXT);
                            return ActionOutcome.failed(NO_REVIEWER);
                        }),
                (TransitionBuilder<Doc, DocStatus, DocTransition> discard) -> discard
                        .action(COLLECT_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(PARENT, PARENT_TEXT);
                            ctx.cascade(DOCS, child, SUBMIT);
                            return ActionOutcome.ok();
                        }));
        UnhandledFailureException nested;
        try (MachineRegistry registry = registry(graph)) {
            nested = assertThrows(UnhandledFailureException.class, () -> registry.of(DOCS).execute(parent, DISCARD));
        }
        assertSame(child, nested.entity());
        assertEquals(frozen(parent, PARENT, PARENT_TEXT), nested.flow());
    }

    /**
     * The rollback of an unhandled failure reaches the steps its step cascaded to: an action that cascades, then
     * returns a failure its edge has no route for, leaves neither its own write nor the cascaded step's in the
     * UnhandledFailureException the call throws, although the cascaded step ran.
     */
    @Test
    void anUnhandledFailureLacksTheWritesOfTheStepsItsStepCascadedTo() {
        Doc parent = new Doc("1", DRAFT);
        Doc child = new Doc("2", DRAFT);
        List<String> ran = new ArrayList<>();
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(CHILD, CHILD_TEXT);
                            ran.add(ctx.entity().id());
                            return ActionOutcome.ok();
                        }),
                (TransitionBuilder<Doc, DocStatus, DocTransition> discard) -> discard
                        .action(COLLECT_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(PARENT, PARENT_TEXT);
                            ctx.cascade(DOCS, child, SUBMIT);
                            return ActionOutcome.failed("nothing to collect");
                        }));
        UnhandledFailureException error;
        try (MachineRegistry registry = registry(graph)) {
            error = assertThrows(UnhandledFailureException.class, () -> registry.of(DOCS).execute(parent, DISCARD));
        }
        assertEquals(List.of("2"), ran);
        assertSame(parent, error.entity());
        assertEquals(frozen(parent), error.flow());
    }

    /**
     * A COLLECT element that aborts is rolled back with its writes before the next element runs; the aggregate the
     * call throws holds the parent's write and the passing element's.
     */
    @Test
    void aCollectAggregateHandsOutTheFlowWithoutTheWritesOfTheFailedElement() {
        Doc parent = new Doc("1", DRAFT);
        Doc failing = new Doc("2", DRAFT);
        Doc passing = new Doc("3", DRAFT);
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.action(REVIEW_ACTION,
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(CHILD, ctx.entity().id());
                            return ctx.entity() == failing ? ActionOutcome.failed(NO_REVIEWER) : ActionOutcome.ok();
                        }),
                (TransitionBuilder<Doc, DocStatus, DocTransition> discard) -> discard.action(COLLECT_ACTION,
                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(PARENT, PARENT_TEXT);
                            ctx.cascadeAll(DOCS, List.of(failing, passing), SUBMIT, CascadePolicy.COLLECT);
                            return ActionOutcome.ok();
                        }));
        CascadeException error;
        try (MachineRegistry registry = registry(graph)) {
            error = assertThrows(CascadeException.class, () -> registry.of(DOCS).execute(parent, DISCARD));
        }
        assertEquals(1, error.errors().size());
        assertEquals(frozen(parent, PARENT, PARENT_TEXT, CHILD, "3"), error.flow());
    }

    /**
     * A commit that finds a state changed while the call ran, and one whose setter throws, hand out every value the
     * steps put.
     */
    @Test
    void aCommitFailureHandsOutTheFlowOfTheSteps() {
        Doc moved = new Doc("1", DRAFT);
        StateMachine<Doc, DocStatus, DocTransition> conflicting = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(BATCH, BATCH_ID);
                            ctx.entity().setStatus(PUBLISHED);
                            return ActionOutcome.ok();
                        })));
        CommitFailedException conflict = assertThrows(CommitFailedException.class,
                () -> conflicting.execute(moved, SUBMIT));
        assertEquals(StatesWritten.NONE, conflict.statesWritten());
        assertEquals(frozen(moved, BATCH, BATCH_ID), conflict.flow());

        Doc unwritable = new Doc("2", DRAFT);
        StateMachine<Doc, DocStatus, DocTransition> refusing = StateMachines.from(docs(
                        (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                                .action(REVIEW_ACTION,
                                        (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                                            ctx.flow().put(BATCH, SECOND_BATCH);
                                            return ActionOutcome.ok();
                                        })))
                .state(Doc::status, (Doc doc, DocStatus status) -> {
                    throw new IllegalStateException("read-only store");
                })
                .build();
        CommitFailedException setter = assertThrows(CommitFailedException.class,
                () -> refusing.execute(unwritable, SUBMIT));
        assertEquals(StatesWritten.PARTIAL, setter.statesWritten());
        assertEquals(frozen(unwritable, BATCH, SECOND_BATCH), setter.flow());
    }

    /**
     * A failing hook's AfterCommitException holds what the steps put and what the hooks wrote up to its throw, the
     * failing hook's own writes included, since a hook's write applies at once.
     */
    @Test
    void anAfterCommitFailureHandsOutTheHooksWritesUpToTheFailingHook() {
        Doc parent = new Doc("1", DRAFT);
        Doc child = new Doc("2", DRAFT);
        IllegalStateException boom = new IllegalStateException(PERSISTENCE_UNAVAILABLE);
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit.afterCommitWith(SECOND_HOOK,
                        (Doc committed, CommitContext<DocStatus, DocTransition> commit) -> {
                            commit.flow().put(COUNT, 2);
                            throw boom;
                        }),
                (TransitionBuilder<Doc, DocStatus, DocTransition> discard) -> discard
                        .action(COLLECT_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(BATCH, BATCH_ID);
                            ctx.cascade(DOCS, child, SUBMIT);
                            return ActionOutcome.ok();
                        })
                        .afterCommitWith(FIRST_HOOK,
                                (Doc committed, CommitContext<DocStatus, DocTransition> commit) ->
                                        commit.flow().put(NOTE, NOTE_TEXT)));
        AfterCommitException error;
        try (MachineRegistry registry = registry(graph)) {
            error = assertThrows(AfterCommitException.class, () -> registry.of(DOCS).execute(parent, DISCARD));
        }
        assertSame(boom, error.getCause());
        assertEquals(SECOND_HOOK, error.hook());
        assertEquals(frozen(parent, BATCH, BATCH_ID, NOTE, NOTE_TEXT, COUNT, 2), error.flow());
    }

    /**
     * Spec R15.3: a failure of another call that crosses an action keeps the flow its own root attached, and the
     * abort of this call, which carries it as cause, holds this call's flow.
     */
    @Test
    void aFailureOfAnotherCallThatCrossesAnActionKeepsItsOwnFlow() {
        Doc doc = new Doc("1", DRAFT);
        Doc otherDoc = OTHER.doc(DRAFT);
        StateMachine<Doc, DocStatus, DocTransition> other = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(NOTE, "other");
                            throw new IllegalStateException("other failed");
                        })));
        StateMachine<Doc, DocStatus, DocTransition> machine = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(BATCH, BATCH_ID);
                            other.async().execute(otherDoc, SUBMIT).join();
                            return ActionOutcome.ok();
                        })));
        TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                () -> machine.execute(doc, SUBMIT));
        CallFailedException cause = assertInstanceOf(CallFailedException.class, error.getCause());
        assertNotSame(error.call(), cause.call());
        assertEquals(frozen(doc, BATCH, BATCH_ID), error.flow());
        assertEquals(frozen(otherDoc, NOTE, "other"), cause.flow());
    }

    /**
     * A reevaluation that fails before it runs an edge has no transaction, so no flow: reading the state, a watch
     * function that throws, and a chain of watch reactions over its limit all carry the empty flow.
     */
    @Test
    void aReevaluationThatFailsBeforeItRunsAnEdgeCarriesTheEmptyFlow() {
        Doc unreadable = new Doc("1", DRAFT);
        StateMachine<Doc, DocStatus, DocTransition> blind = StateMachines.from(docs(UnaryOperator.identity()))
                .state((Doc doc) -> {
                    throw new IllegalStateException(UNREADABLE);
                }, Doc::setStatus)
                .build();
        TransitionAbortedException read = assertThrows(TransitionAbortedException.class,
                () -> blind.reevaluate(unreadable));
        assertEquals(CallPhase.RESOLVE, read.phase());
        assertSame(FlowView.empty(), read.flow());

        GraphDefinition<Doc, DocStatus, DocTransition> broken = graphWhoseWatchConditionThrows();
        TransitionAbortedException watch = assertThrows(TransitionAbortedException.class,
                () -> standalone(broken).reevaluate(new Doc("2", DRAFT)));
        assertEquals(CallPhase.RESOLVE, watch.phase());
        assertSame(FlowView.empty(), watch.flow());

        GraphDefinition<Doc, DocStatus, DocTransition> pingPong = graphWhoseWatchesPingPong();
        try (MachineRegistry registry = MachineRegistry.builder()
                .add(StateMachines.from(pingPong).state(Doc::status, Doc::setStatus).identity(Doc::id))
                .maxWatchChain(1)
                .build()) {
            Outcome<Doc, DocStatus, DocTransition> root = registry.of(DOCS).execute(new Doc("3", DRAFT), SUBMIT);
            Reaction.Done first = assertInstanceOf(Reaction.Done.class, root.reactions().get(0));
            Reaction.Aborted second = assertInstanceOf(Reaction.Aborted.class,
                    first.outcome().reactions().get(0));
            WatchChainExceededException chain = assertInstanceOf(WatchChainExceededException.class, second.cause());
            assertSame(FlowView.empty(), chain.flow());
        }
    }

    /** A watch of DRAFT on the doc itself whose condition throws. */
    private static GraphDefinition<Doc, DocStatus, DocTransition> graphWhoseWatchConditionThrows() {
        return docStates()
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(DISCARD, DRAFT, ARCHIVED).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .watch(DRAFT, DOCS, (Doc owner) -> List.of(owner), (Doc moved) -> Optional.of(moved))
                    .when(BROKEN, (Doc owner, Collection<? extends Doc> peers,
                            PeerView<Doc, DocStatus, DocTransition> view) -> {
                        throw new IllegalStateException(CONDITION_BROKEN);
                    }).execute(SUBMIT)
                    .endWatch()
                .build();
    }

    /** DRAFT and REVIEW watch the doc itself and submit and send it back for ever, until maxWatchChain stops them. */
    private static GraphDefinition<Doc, DocStatus, DocTransition> graphWhoseWatchesPingPong() {
        return docStates().allowsCycle(REVIEW)
                .transition(SUBMIT, DRAFT, REVIEW).endTransition()
                .transition(SEND_BACK, REVIEW, DRAFT).endTransition()
                .transition(PUBLISH, REVIEW, PUBLISHED).endTransition()
                .transition(ARCHIVE, PUBLISHED, ARCHIVED).endTransition()
                .watch(DRAFT, DOCS, (Doc owner) -> List.of(owner), (Doc moved) -> Optional.of(moved))
                    .when(ALWAYS, (Doc owner, Collection<? extends Doc> peers,
                            PeerView<Doc, DocStatus, DocTransition> view) -> true).execute(SUBMIT)
                    .endWatch()
                .watch(REVIEW, DOCS, (Doc owner) -> List.of(owner), (Doc moved) -> Optional.of(moved))
                    .when(ALWAYS, (Doc owner, Collection<? extends Doc> peers,
                            PeerView<Doc, DocStatus, DocTransition> view) -> true).execute(SEND_BACK)
                    .endWatch()
                .build();
    }

    /** Spec D17: an Error propagates as itself and carries no flow; the hook's Error too. */
    @Test
    void anErrorPropagatesUnchangedAndCarriesNoFlow() {
        Fatal fatal = new Fatal(INVARIANT_BROKEN);
        StateMachine<Doc, DocStatus, DocTransition> acting = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(BATCH, BATCH_ID);
                            throw fatal;
                        })));
        assertSame(fatal, assertThrows(Fatal.class, () -> acting.execute(new Doc("1", DRAFT), SUBMIT)));
        StateMachine<Doc, DocStatus, DocTransition> hooked = standalone(docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .afterCommitWith(PERSIST_HOOK,
                                (Doc committed, CommitContext<DocStatus, DocTransition> commit) -> {
                                    commit.flow().put(NOTE, NOTE_TEXT);
                                    throw fatal;
                                })));
        assertSame(fatal, assertThrows(Fatal.class, () -> hooked.execute(new Doc("2", DRAFT), SUBMIT)));
    }

    /**
     * The observers receive the outcome and the failure the caller gets, so they read the same flow: the root
     * attaches the flow to its failure before it tells them.
     */
    @Test
    void theObserversReadTheFlowTheCallerReceives() {
        List<FlowView> observed = new ArrayList<>();
        MachineObserver observer = new MachineObserver() {
            @Override
            public void onCompleted(MachineCall call, Outcome<?, ?, ?> outcome, Duration elapsed) {
                observed.add(outcome.flow());
            }

            @Override
            public void onFailed(MachineCall call, CallFailure failure, Duration elapsed) {
                observed.add(((CallFailedException) failure.error()).flow());
            }
        };
        Doc applied = new Doc("1", DRAFT);
        Doc aborted = new Doc("2", DRAFT);
        GraphDefinition<Doc, DocStatus, DocTransition> graph = docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            ctx.flow().put(BATCH, ctx.entity().id());
                            if (ctx.entity() == aborted) {
                                throw new IllegalStateException(REVIEWER_UNAVAILABLE);
                            }
                            return ActionOutcome.ok();
                        }));
        Outcome<Doc, DocStatus, DocTransition> outcome;
        TransitionAbortedException error;
        try (MachineRegistry registry = MachineRegistry.builder()
                .add(StateMachines.from(graph).state(Doc::status, Doc::setStatus).identity(Doc::id))
                .observer(observer)
                .build()) {
            outcome = registry.of(DOCS).execute(applied, SUBMIT);
            error = assertThrows(TransitionAbortedException.class, () -> registry.of(DOCS).execute(aborted, SUBMIT));
        }
        assertEquals(2, observed.size());
        assertSame(outcome.flow(), observed.get(0));
        assertSame(error.flow(), observed.get(1));
        assertEquals(frozen(aborted, BATCH, "2"), observed.get(1));
    }

    /**
     * Review Focus 1: the handed-out flow has no owner thread. Another thread reads the flow of an outcome and of a
     * failure after the call returned, and the caller of an asynchronous call reads the flow its executor's thread
     * froze. Nothing reaches the live flow any more: a handle an action kept, and the view a guard kept, throw
     * StaleContextException on every operation, and the handed-out flow does not change.
     */
    @Test
    void anotherThreadReadsTheHandedOutFlowAndAKeptHandleIsStale() throws InterruptedException {
        AtomicReference<Optional<FlowContext>> kept =
                new AtomicReference<>(Optional.empty());
        AtomicReference<Optional<FlowView>> guardView =
                new AtomicReference<>(Optional.empty());
        Doc applied = new Doc("1", DRAFT);
        Doc aborted = new Doc("2", DRAFT);
        GraphDefinition<Doc, DocStatus, DocTransition> graph =
                graphWhoseStepsKeepTheirFlow(kept, guardView, aborted);
        StateMachine<Doc, DocStatus, DocTransition> machine = standalone(graph);
        Doc queued = new Doc("3", DRAFT);
        Outcome<Doc, DocStatus, DocTransition> outcome = machine.execute(applied, SUBMIT);
        TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                () -> machine.execute(aborted, SUBMIT));
        List<Object> read = new ArrayList<>();
        Thread reader = new Thread(() -> {
            for (FlowView flow : List.of(outcome.flow(), error.flow())) {
                read.add(flow.get(BATCH));
                read.add(List.copyOf(flow.keys()));
                read.add(flow.entity().orElseThrow());
                read.add(flow.entity(Doc.class).orElseThrow());
            }
        });
        reader.start();
        reader.join();
        assertEquals(List.of(Optional.of("1"), List.of(BATCH), applied, applied,
                Optional.of("2"), List.of(BATCH), aborted, aborted), read);

        Outcome<Doc, DocStatus, DocTransition> async = machine.async().execute(queued, SUBMIT).join();
        assertEquals(frozen(queued, BATCH, "3"), async.flow());

        assertThrows(StaleContextException.class, () -> kept.get().orElseThrow().get(BATCH));
        assertThrows(StaleContextException.class, () -> kept.get().orElseThrow().keys());
        assertThrows(StaleContextException.class, () -> kept.get().orElseThrow().entity());
        assertThrows(StaleContextException.class, () -> kept.get().orElseThrow().put(BATCH, SECOND_BATCH));
        assertThrows(StaleContextException.class, () -> kept.get().orElseThrow().remove(BATCH));
        assertThrows(StaleContextException.class, () -> guardView.get().orElseThrow().keys());
        assertEquals(frozen(queued, BATCH, "3"), async.flow());
    }

    /**
     * The guard keeps its view and the action its handle; the action puts the doc's id and fails for
     * {@code failing}.
     */
    private static GraphDefinition<Doc, DocStatus, DocTransition> graphWhoseStepsKeepTheirFlow(
            AtomicReference<Optional<FlowContext>> kept, AtomicReference<Optional<FlowView>> guardView, Doc failing) {
        return docs(
                (TransitionBuilder<Doc, DocStatus, DocTransition> submit) -> submit
                        .guard(READY_GUARD, (GuardContext<Doc, DocStatus, DocTransition> ctx) -> {
                            guardView.set(Optional.of(ctx.flow()));
                            return GuardResult.pass();
                        })
                        .action(REVIEW_ACTION, (TransitionContext<Doc, DocStatus, DocTransition> ctx) -> {
                            kept.set(Optional.of(ctx.flow()));
                            ctx.flow().put(BATCH, ctx.entity().id());
                            if (ctx.entity() == failing) {
                                throw new IllegalStateException(REVIEWER_UNAVAILABLE);
                            }
                            return ActionOutcome.ok();
                        }));
    }
}
