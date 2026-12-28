package io.github.graphmaquina.semantics;

import static io.github.graphmaquina.fixtures.CallbackNames.SUBMITTED;
import static io.github.graphmaquina.fixtures.SharedReasons.BLOCKED;
import static io.github.graphmaquina.fixtures.SharedTexts.DECLINED;
import static io.github.graphmaquina.fixtures.TicketMachineFixture.Id.APPROVE;
import static io.github.graphmaquina.fixtures.TicketMachineFixture.Id.AUTO_APPROVE;
import static io.github.graphmaquina.fixtures.TicketMachineFixture.Id.FAIL;
import static io.github.graphmaquina.fixtures.TicketMachineFixture.Id.SUBMIT;
import static io.github.graphmaquina.fixtures.TicketMachineFixture.KEY;
import static io.github.graphmaquina.fixtures.TicketMachineFixture.State.DONE;
import static io.github.graphmaquina.fixtures.TicketMachineFixture.State.OPEN;
import static io.github.graphmaquina.fixtures.TicketMachineFixture.State.REVIEW;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.error.CascadeCycleException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.error.UnhandledFailureException;
import io.github.graphmaquina.fixtures.TicketMachineFixture.Id;
import io.github.graphmaquina.fixtures.TicketMachineFixture.Names;
import io.github.graphmaquina.fixtures.TicketMachineFixture.State;
import io.github.graphmaquina.fixtures.TicketMachineFixture.Ticket;
import io.github.graphmaquina.fixtures.TicketMachineFixture;
import io.github.graphmaquina.name.HookName;
import io.github.graphmaquina.runtime.MachineRegistry;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Failure routes and cascades within one transaction: only the recovering edge commits its action and hook, taken
 * as declared and from the failed edge's origin; two identifiers to one state stay two edges; a cascade to an entity
 * in flight is a cycle naming the identifier executing, the recovering one during a recovery; a cascade resolves
 * from the pending state an earlier one left; a failure route undoes the cascades of the failed action, restoring
 * the state, pending or committed, each peer held before and running none of their hooks; a cascade with no edge
 * aborts the transaction; and a failure with no route is unhandled.
 */
class GraphCascadeTest {

    /** The hook of the edge that recovers. */
    private static final HookName RECOVERED = new HookName("recovered");

    /**
     * The peer the tests that cascade to a second entity drive; the actions reach it through this field, not through
     * a lookup.
     */
    final Ticket peer = new Ticket(9, OPEN);

    /** What {@code hook} notes when it runs for {@code ticket}. */
    private static String ran(HookName hook, Ticket ticket) {
        return hook.value() + ":" + ticket.id;
    }

    @Test void onlyTheRecoveringEdgeCommitsItsActionAndHook() {
        GraphDefinition<Ticket,State,Id> graph = TicketMachineFixture.states()
            .transition(SUBMIT, OPEN, REVIEW).endTransition()
            .transition(APPROVE, REVIEW, DONE)
                .action(Names.APPROVE, ctx -> ActionOutcome.failed(DECLINED))
                .onFailure(FAIL).endTransition()
            .transition(FAIL, REVIEW, DONE)
                .action(Names.RECOVER, TicketMachineFixture.logging(Names.RECOVER))
                .afterCommitWith(RECOVERED, (ticket, commit) -> ticket.calls.add(commit.transition().name()))
                .endTransition().build();
        try (MachineRegistry registry = TicketMachineFixture.registry(graph)) {
            Ticket ticket = new Ticket(1, REVIEW);
            Outcome<Ticket,State,Id> result = registry.of(KEY).execute(ticket, APPROVE);
            assertInstanceOf(Outcome.Failed.class, result);
            assertEquals(List.of(Names.RECOVER.value(), FAIL.name()), ticket.calls);
            assertEquals(DONE, result.recordedState());
        }
    }

    /** The recovering edge is taken as declared: its guards are skipped and its own onFailure is not chained. */
    @Test void theRecoveringEdgeSkipsItsGuardsAndDoesNotChainItsOwnRoute() {
        List<String> guards = new ArrayList<>();
        GraphDefinition<Ticket,State,Id> graph = TicketMachineFixture.states()
                .transition(SUBMIT, OPEN, REVIEW).endTransition()
                .transition(APPROVE, REVIEW, DONE)
                    .action(Names.APPROVE, ctx -> ActionOutcome.failed(DECLINED))
                    .onFailure(FAIL).endTransition()
                .transition(FAIL, REVIEW, DONE)
                    .guard(Names.NEVER_ADMITS, ctx -> {
                        guards.add(Names.NEVER_ADMITS.value());
                        return GuardResult.reject(BLOCKED);
                    })
                    .action(Names.RECOVER, ctx -> ActionOutcome.failed("cannot recover either"))
                    .onFailure(AUTO_APPROVE).endTransition()
                .transition(AUTO_APPROVE, REVIEW, DONE)
                    .action(Names.AUTO, TicketMachineFixture.logging(Names.AUTO))
                    .endTransition().build();
        try (MachineRegistry registry = TicketMachineFixture.registry(graph)) {
            Ticket ticket = new Ticket(1, REVIEW);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(KEY).execute(ticket, APPROVE));
            assertTrue(error.getMessage().contains("failure route"));
            assertEquals(List.of(), guards);
            assertEquals(List.of(), ticket.calls);
            assertEquals(REVIEW, ticket.state);
        }
    }

    /** Two identifiers reaching the same state are two edges: asking for one never runs the other. */
    @Test void twoIdentifiersToTheSameDestinationDoNotMerge() {
        GraphDefinition<Ticket,State,Id> graph = TicketMachineFixture.builder()
                .transition(AUTO_APPROVE, REVIEW, DONE)
                    .action(Names.AUTO, TicketMachineFixture.logging(Names.AUTO))
                    .endTransition().build();
        try (MachineRegistry registry = TicketMachineFixture.registry(graph)) {
            Ticket manual = new Ticket(1, REVIEW);
            Ticket automatic = new Ticket(2, REVIEW);
            registry.of(KEY).execute(manual, APPROVE);
            registry.of(KEY).execute(automatic, AUTO_APPROVE);
            assertEquals(List.of(Names.MANUAL.value()), manual.calls);
            assertEquals(List.of(Names.AUTO.value()), automatic.calls);
            assertEquals(DONE, manual.state);
            assertEquals(DONE, automatic.state);
        }
    }

    /** Asking again for the very identifier already in flight is a cycle. */
    @Test void recursionOnAnEntityInFlightFailsEvenWithTheSameIdentifier() {
        GraphDefinition<Ticket,State,Id> graph = TicketMachineFixture.states()
                .transition(SUBMIT, OPEN, REVIEW)
                    .action(Names.SUBMIT, ctx -> {
                        ctx.cascade(KEY, ctx.entity(), SUBMIT);
                        return ActionOutcome.ok();
                    })
                    .endTransition()
                .transition(APPROVE, REVIEW, DONE).endTransition().build();
        try (MachineRegistry registry = TicketMachineFixture.registry(graph)) {
            Ticket ticket = new Ticket(1, OPEN);
            CascadeCycleException error = assertThrows(CascadeCycleException.class,
                    () -> registry.of(KEY).execute(ticket, SUBMIT));
            assertEquals(SUBMIT, error.inFlightTransition());
            assertEquals(SUBMIT, error.requestedTransition());
            assertEquals(OPEN, ticket.state);
        }
    }

    /** A recovery replaces the failed edge as the identity currently executing for the entity. */
    @Test void recursionDuringRecoveryReportsTheRecoveringIdentity() {
        GraphDefinition<Ticket,State,Id> graph = TicketMachineFixture.states()
                .transition(SUBMIT, OPEN, REVIEW).endTransition()
                .transition(APPROVE, REVIEW, DONE).action(Names.APPROVE, ctx -> ActionOutcome.failed(DECLINED))
                    .onFailure(FAIL).endTransition()
                .transition(FAIL, REVIEW, DONE).action(Names.RECOVER, ctx -> {
                    assertEquals(FAIL, ctx.transition());
                    ctx.cascade(KEY, ctx.entity(), FAIL);
                    return ActionOutcome.ok();
                }).afterCommit(RECOVERED, ticket -> ticket.calls.add(RECOVERED.value())).endTransition().build();
        try (MachineRegistry registry = TicketMachineFixture.registry(graph)) {
            Ticket ticket = new Ticket(1, REVIEW);
            CascadeCycleException error = assertThrows(CascadeCycleException.class,
                    () -> registry.of(KEY).execute(ticket, APPROVE));
            assertEquals(FAIL, error.inFlightTransition());
            assertEquals(FAIL, error.requestedTransition());
            assertEquals(List.of(APPROVE, FAIL), error.journal().stream().map(record -> record.transition()).toList());
            assertEquals(REVIEW, ticket.state);
            assertEquals(List.of(), ticket.calls);
        }
    }

    /** Once a cascade has finished, the peer's pending state is what the next request resolves against. */
    @Test void afterACascadeHasFinishedTheNextOneResolvesFromThePendingState() {
        List<String> steps = new ArrayList<>();
        GraphDefinition<Ticket,State,Id> graph = TicketMachineFixture.states()
                .transition(SUBMIT, OPEN, REVIEW)
                    .action(Names.SUBMIT, ctx -> {
                        steps.add("submit@" + ctx.depth());
                        return ActionOutcome.ok();
                    })
                    .endTransition()
                .transition(APPROVE, REVIEW, DONE)
                    .action(Names.APPROVE, ctx -> {
                        if (ctx.depth() == 0) {
                            ctx.cascade(KEY, peer, SUBMIT);
                            ctx.cascade(KEY, peer, APPROVE);
                        } else {
                            steps.add("approve@" + ctx.depth());
                        }
                        return ActionOutcome.ok();
                    }).endTransition().build();
        try (MachineRegistry registry = TicketMachineFixture.registry(graph)) {
            Ticket owner = new Ticket(1, REVIEW);
            assertInstanceOf(Outcome.Applied.class, registry.of(KEY).execute(owner, APPROVE));
            assertEquals(List.of("submit@1", "approve@1"), steps);
            assertEquals(DONE, peer.state);
            assertEquals(DONE, owner.state);
        }
    }

    /** A cascade rolled back by the caller's failure neither moves the peer nor runs its hook. */
    @Test void hooksOfRevertedEdgesDoNotRunAndRecoveryResolvesFromTheOriginalOrigin() {
        List<String> hooks = new ArrayList<>();
        GraphDefinition<Ticket,State,Id> graph = TicketMachineFixture.states()
                .transition(SUBMIT, OPEN, REVIEW)
                    .afterCommit(SUBMITTED, ticket -> hooks.add(ran(SUBMITTED, ticket)))
                    .endTransition()
                .transition(APPROVE, REVIEW, DONE)
                    .action(Names.APPROVE, ctx -> {
                        ctx.cascade(KEY, peer, SUBMIT);
                        return ActionOutcome.failed(DECLINED);
                    })
                    .onFailure(FAIL).endTransition()
                .transition(FAIL, REVIEW, DONE)
                    .action(Names.RECOVER, ctx -> {
                        ctx.entity().calls.add("recover from " + ctx.from());
                        return ActionOutcome.ok();
                    })
                    .afterCommit(RECOVERED, ticket -> hooks.add(ran(RECOVERED, ticket))).endTransition()
                .build();
        try (MachineRegistry registry = TicketMachineFixture.registry(graph)) {
            Ticket owner = new Ticket(1, REVIEW);
            Outcome<Ticket,State,Id> result = registry.of(KEY).execute(owner, APPROVE);
            assertInstanceOf(Outcome.Failed.class, result);
            assertEquals(List.of("recover from REVIEW"), owner.calls);
            assertEquals(OPEN, peer.state);
            assertEquals(DONE, owner.state);
            assertEquals(List.of("recovered:1"), hooks);
        }
    }

    /** A cascade that resolves no edge aborts the whole transaction rather than picking another route. */
    @Test void aCascadeWithNoEdgeAbortsTheWholeTransaction() {
        GraphDefinition<Ticket,State,Id> graph = TicketMachineFixture.states()
                .transition(SUBMIT, OPEN, REVIEW).endTransition()
                .transition(APPROVE, REVIEW, DONE)
                    .action(Names.APPROVE, ctx -> {
                        ctx.cascade(KEY, peer, APPROVE);
                        return ActionOutcome.ok();
                    })
                    .endTransition().build();
        try (MachineRegistry registry = TicketMachineFixture.registry(graph)) {
            Ticket owner = new Ticket(1, REVIEW);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(KEY).execute(owner, APPROVE));
            assertTrue(error.getMessage().contains("rejected inside a cascade"));
            assertEquals(REVIEW, owner.state);
            assertEquals(OPEN, peer.state);
        }
    }

    /** A failure with no route at all is unhandled, and nothing is written. */
    @Test void aFailureWithoutARouteIsUnhandled() {
        GraphDefinition<Ticket,State,Id> graph = TicketMachineFixture.builder()
                .transition(AUTO_APPROVE, REVIEW, DONE)
                    .action(Names.AUTO, ctx -> ActionOutcome.failed(DECLINED)).endTransition().build();
        try (MachineRegistry registry = TicketMachineFixture.registry(graph)) {
            Ticket ticket = new Ticket(1, REVIEW);
            assertThrows(UnhandledFailureException.class, () -> registry.of(KEY).execute(ticket, AUTO_APPROVE));
            assertEquals(REVIEW, ticket.state);
        }
    }

    /**
     * A failure route restores what the discarded child had left pending on a peer, not the peer's committed
     * state: the recovery reads REVIEW, which no entity holds yet, and the discarded hop runs no hook.
     */
    @Test void aFailureRouteRestoresThePendingStateAnEarlierCascadeGaveThePeer() {
        List<String> hooks = new ArrayList<>();
        List<State> seen = new ArrayList<>();
        Ticket child = new Ticket(2, REVIEW);
        GraphDefinition<Ticket,State,Id> graph = TicketMachineFixture.states()
                .transition(SUBMIT, OPEN, REVIEW)
                    .afterCommit(SUBMITTED, ticket -> hooks.add(ran(SUBMITTED, ticket)))
                    .endTransition()
                .transition(APPROVE, REVIEW, DONE)
                    .action(Names.APPROVE, ctx -> {
                        if (ctx.depth() == 0) {
                            ctx.cascade(KEY, peer, SUBMIT);
                            ctx.cascade(KEY, child, APPROVE);
                            return ActionOutcome.ok();
                        }
                        ctx.cascade(KEY, peer, AUTO_APPROVE);
                        return ActionOutcome.failed(DECLINED);
                    })
                    .afterCommit(new HookName("approved"), ticket -> hooks.add("approved:" + ticket.id))
                    .onFailure(FAIL).endTransition()
                .transition(AUTO_APPROVE, REVIEW, DONE)
                    .afterCommit(new HookName("auto"), ticket -> hooks.add("auto:" + ticket.id)).endTransition()
                .transition(FAIL, REVIEW, DONE)
                    .action(Names.RECOVER, ctx -> {
                        seen.add(ctx.peer(KEY).stateOf(peer));
                        return ActionOutcome.ok();
                    })
                    .afterCommit(RECOVERED, ticket -> hooks.add(ran(RECOVERED, ticket))).endTransition()
                .build();
        try (MachineRegistry registry = TicketMachineFixture.registry(graph)) {
            Ticket owner = new Ticket(1, REVIEW);
            Outcome<Ticket,State,Id> result = registry.of(KEY).execute(owner, APPROVE);
            assertInstanceOf(Outcome.Applied.class, result);
            Outcome.Applied<Ticket,State,Id> applied = (Outcome.Applied<Ticket,State,Id>) result;
            assertEquals(List.of(REVIEW), seen);
            assertEquals(DONE, owner.state);
            assertEquals(DONE, child.state);
            assertEquals(REVIEW, peer.state);
            assertEquals(List.of("approved:1", "submitted:9", "recovered:2"), hooks);
            assertEquals(List.of(APPROVE, SUBMIT, FAIL),
                    applied.records().stream().map(record -> record.transition()).toList());
        }
    }
}
