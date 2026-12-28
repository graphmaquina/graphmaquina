package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.RecoveryFixtures.PROVIDER_BUSY;
import static io.github.graphmaquina.fixtures.RecoveryFixtures.PUBLISH_ACTION;
import static io.github.graphmaquina.fixtures.RecoveryFixtures.hops;
import static io.github.graphmaquina.fixtures.RecoveryFixtures.unavailable;
import static io.github.graphmaquina.runtime.GivenReasons.RETRY_REFUSED;
import static io.github.graphmaquina.runtime.Publications.PROVIDER_DOWN;
import static io.github.graphmaquina.runtime.Publications.RETRY_ACTION;
import static io.github.graphmaquina.runtime.Publications.kindOf;
import static io.github.graphmaquina.runtime.Publications.logged;
import static io.github.graphmaquina.runtime.Publications.writtenTicket;
import static io.github.graphmaquina.runtime.Role.FAILING;
import static io.github.graphmaquina.runtime.Role.FIRST;
import static io.github.graphmaquina.runtime.Role.LAST;
import static io.github.graphmaquina.runtime.Role.PEER;
import static io.github.graphmaquina.runtime.Role.REFUSED;
import static io.github.graphmaquina.runtime.Role.ROOT;
import static io.github.graphmaquina.runtime.ThrownNames.THE_POISON;
import static io.github.graphmaquina.runtime.ThrownNames.causedBy;
import static io.github.graphmaquina.runtime.ThrownNames.withCause;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CascadePolicy;
import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.PeerView;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.TransitionAction;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.CascadeCycleException;
import io.github.graphmaquina.error.CascadeDepthExceededException;
import io.github.graphmaquina.error.CascadeException;
import io.github.graphmaquina.error.CascadeStep;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.fixtures.RecoveryFixtures;
import io.github.graphmaquina.fixtures.RecoveryFixtures.InvalidResponseException;
import io.github.graphmaquina.fixtures.RecoveryFixtures.PublicationFailures;
import io.github.graphmaquina.fixtures.RecoveryFixtures.ServiceUnavailableException;
import io.github.graphmaquina.fixtures.RecoveryFixtures.Ticket;
import io.github.graphmaquina.fixtures.RecoveryFixtures.TicketChange;
import io.github.graphmaquina.fixtures.RecoveryFixtures.TicketState;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.CallbackName;
import io.github.graphmaquina.name.HookName;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * Typed recovery inside a unit of work. A recovery rolls back every hop the failed action cascaded, so only the
 * recovery's own path commits. A peer's routed failure is provisional: the parent action sees its failure kind, and
 * the peer's recovery commits with the root, or goes when the parent recovers or aborts. A poisoned unit of work takes
 * no recovery. A recovery's own cascades follow the current limits: the depth limit, COLLECT with its savepoints and
 * its poison, and the cycle a recovery makes when it cascades back into the ticket in flight.
 */
class CascadeRecoveryTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        DRAFT_LISTING_GOES_LIVE_OR_IS_SUSPENDED("a draft listing goes live or is suspended"),
        LIVE_LISTING_IS_ONLY_WITHDRAWN("a live listing is only withdrawn"),
        SUSPENDED_LISTING_IS_ONLY_WITHDRAWN("a suspended listing is only withdrawn");

        private final String text;
    }

    /** States of a listing, the peer that a ticket's publication puts live. */
    enum ListingState { DRAFT, LIVE, SUSPENDED, WITHDRAWN }

    /** Transition identifiers of a listing. */
    enum ListingChange { GO_LIVE, SUSPEND, WITHDRAW }

    /** A listing: its state, how many times the engine wrote it, and the actions and hooks that ran on it. */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    static final class Listing {
        final String id;
        ListingState state = ListingState.DRAFT;
        int stateWrites;
        final List<CallbackName> calls = new ArrayList<>();

        /** Identified by its number, which the id writes after {@code l}. */
        Listing(int number) {
            this("l" + number);
        }
    }

    /** The names of the listing's actions, which each also logs on its listing. */
    static final ActionName GO_LIVE_ACTION = new ActionName("go live");
    static final ActionName SUSPEND_ACTION = new ActionName("suspend");

    /** The names of the listing's hooks, which each also logs on its listing. */
    static final HookName WENT_LIVE_HOOK = new HookName("went live");
    static final HookName SUSPENDED_HOOK = new HookName("suspended");

    /** What a listing action that throws says. */
    private static final String LISTING_DOWN = "listing service down";

    /** What a listing action that fails with the kind Rejected says. */
    private static final String LISTING_REFUSED = "listing refused";

    /** What a recovery action does with the failure of its own cascade, as the label of a scenario says it. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private enum RecoveryResponse {
        LETS_IT_THROUGH("the recovery lets it through"), CATCHES_IT("the recovery catches it");

        private final String label;
    }

    static final MachineKey<Listing, ListingState, ListingChange> LISTINGS =
            MachineKey.of(Listing.class, ListingState.class, ListingChange.class);

    /**
     * {@link Publications#tickets} with PUBLISH configured by {@code publish} and SCHEDULE_RETRY by {@code retry}.
     * RECORD_REJECTION and MARK_INTEGRATION_FAILED run an action that logs their name, so that a route nobody expects
     * shows in the ticket's calls.
     */
    private static GraphDefinition<Ticket, TicketState, TicketChange> tickets(
            UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>> publish,
            UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>> retry) {
        return Publications.tickets(publish, retry, CascadeRecoveryTest::logsOnTicket);
    }

    /**
     * DRAFT -GO_LIVE-> LIVE runs {@code goLive}, and a failure of the kind Rejected recovers through
     * DRAFT -SUSPEND-> SUSPENDED, which runs {@code suspend}; each of the two logs from a hook once committed. LIVE
     * and SUSPENDED are only withdrawn, so a LIVE listing has no SUSPEND.
     */
    private static GraphDefinition<Listing, ListingState, ListingChange> listings(
            TransitionAction<Listing, ListingState, ListingChange> goLive,
            TransitionAction<Listing, ListingState, ListingChange> suspend) {
        return StateGraph.define(LISTINGS)
                .initial(ListingState.DRAFT).terminal(ListingState.WITHDRAWN)
                .statePolicy(ListingState.DRAFT, Reason.DRAFT_LISTING_GOES_LIVE_OR_IS_SUSPENDED)
                .statePolicy(ListingState.LIVE, Reason.LIVE_LISTING_IS_ONLY_WITHDRAWN)
                .statePolicy(ListingState.SUSPENDED, Reason.SUSPENDED_LISTING_IS_ONLY_WITHDRAWN)
                .transition(ListingChange.GO_LIVE, ListingState.DRAFT, ListingState.LIVE)
                        .action(GO_LIVE_ACTION, goLive)
                        .recover(PublicationFailures.Rejected.class, ListingChange.SUSPEND)
                        .afterCommit(WENT_LIVE_HOOK,
                                (Listing listing) -> listing.calls.add(WENT_LIVE_HOOK))
                        .endTransition()
                .transition(ListingChange.SUSPEND, ListingState.DRAFT, ListingState.SUSPENDED)
                        .action(SUSPEND_ACTION, suspend)
                        .afterCommit(SUSPENDED_HOOK,
                                (Listing listing) -> listing.calls.add(SUSPENDED_HOOK))
                        .endTransition()
                .transition(ListingChange.WITHDRAW, ListingState.LIVE, ListingState.WITHDRAWN).endTransition()
                .transition(ListingChange.WITHDRAW, ListingState.SUSPENDED, ListingState.WITHDRAWN).endTransition()
                .build();
    }

    /**
     * A registry of the ticket machine, whose setter counts each write as {@link RecoveryFixtures#machine}'s does,
     * and of the listing machine, whose setter counts its own; cascades go at most {@code maxCascadeDepth} deep.
     */
    private static MachineRegistry registry(GraphDefinition<Ticket, TicketState, TicketChange> tickets,
                                            GraphDefinition<Listing, ListingState, ListingChange> listings,
                                            int maxCascadeDepth) {
        return MachineRegistry.builder()
                .add(StateMachines.from(tickets)
                        .state((Ticket ticket) -> ticket.state, (Ticket ticket, TicketState state) -> {
                            ticket.state = state;
                            ticket.stateWrites++;
                        })
                        .identity((Ticket ticket) -> ticket.id)
                        .asyncTimeout(Duration.ofSeconds(5)))
                .add(StateMachines.from(listings)
                        .state((Listing listing) -> listing.state, (Listing listing, ListingState state) -> {
                            listing.state = state;
                            listing.stateWrites++;
                        })
                        .identity((Listing listing) -> listing.id))
                .maxCascadeDepth(maxCascadeDepth)
                .build();
    }

    /** A synchronous ticket action that logs {@code name} on the ticket and succeeds. */
    private static TransitionAction<Ticket, TicketState, TicketChange> logsOnTicket(ActionName name) {
        return (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
            ctx.entity().calls.add(name.value());
            return ActionOutcome.ok();
        };
    }

    /** A synchronous listing action that logs {@code name} on the listing and succeeds. */
    private static TransitionAction<Listing, ListingState, ListingChange> logsOnListing(ActionName name) {
        return (TransitionContext<Listing, ListingState, ListingChange> ctx) -> {
            ctx.entity().calls.add(name);
            return ActionOutcome.ok();
        };
    }

    /** The state a listing is left in and how many times the engine wrote it. */
    private record Written(ListingState state, int times) { }

    private static final Written NEVER_WRITTEN = new Written(ListingState.DRAFT, 0);

    private static Written written(Listing listing) {
        return new Written(listing.state, listing.stateWrites);
    }

    /** How a call ended: a line about the call and its ticket, and what the engine wrote on the listing. */
    private record End(String endText, Written listing) { }

    /** The two failures of PUBLISH that its rule for the kind Unavailable takes, each under what it does. */
    private static Map<String, Function<TransitionContext<Ticket, TicketState, TicketChange>, ActionOutcome>>
            failuresOfTheRule() {
        Map<String, Function<TransitionContext<Ticket, TicketState, TicketChange>, ActionOutcome>> failures =
                new LinkedHashMap<>();
        failures.put("returns the kind", (TransitionContext<Ticket, TicketState, TicketChange> ctx) ->
                ActionOutcome.failed(PublicationFailures.Unavailable.class, PROVIDER_BUSY));
        failures.put("throws the rule's type", (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
            throw new ServiceUnavailableException(PROVIDER_DOWN);
        });
        return failures;
    }

    /**
     * The failed PUBLISH had cascaded GO_LIVE to its listing, which applied, before it failed by returning the kind
     * Unavailable or by throwing the type its rule lists. The recovery rolls that hop back: SCHEDULE_RETRY reads the
     * listing in DRAFT again, so its own cascade, SUSPEND, which a LIVE listing does not have, applies. The call
     * commits the recovery's path alone; the discarded hop is never written and its hook never runs.
     */
    @Test
    void aRecoveryRollsBackTheHopsTheFailedActionCascaded() {
        Map<String, Function<TransitionContext<Ticket, TicketState, TicketChange>, ActionOutcome>> failures =
                failuresOfTheRule();
        for (Map.Entry<String, Function<TransitionContext<Ticket, TicketState, TicketChange>, ActionOutcome>> failure
                : failures.entrySet()) {
            Listing listing = new Listing(1);
            List<String> seen = new ArrayList<>();
            GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = tickets(
                    (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> RecoveryFixtures.exampleRules(
                            publish.action(PUBLISH_ACTION,
                                    (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                                        seen.add(ctx.transition() + " cascaded " + ListingChange.GO_LIVE + ": "
                                                + ctx.cascade(LISTINGS, listing, ListingChange.GO_LIVE).code());
                                        return failure.getValue().apply(ctx);
                                    })),
                    (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry.action(RETRY_ACTION,
                            (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                                seen.add(ctx.transition() + " reads " + ctx.peer(LISTINGS).stateOf(listing));
                                seen.add(ctx.transition() + " cascaded " + ListingChange.SUSPEND + ": "
                                        + ctx.cascade(LISTINGS, listing, ListingChange.SUSPEND).code());
                                return ActionOutcome.ok();
                            }));
            try (MachineRegistry registry = registry(ticketGraph,
                    listings(logsOnListing(GO_LIVE_ACTION), logsOnListing(SUSPEND_ACTION)), 10)) {
                Ticket ticket = new Ticket(1);
                Outcome<Ticket, TicketState, TicketChange> outcome =
                        registry.of(RecoveryFixtures.KEY).execute(ticket, TicketChange.PUBLISH);
                String scenario = failure.getKey();
                assertEquals(Optional.of(PublicationFailures.Unavailable.class),
                        outcome.asFailed().orElseThrow().failureKind(), scenario);
                assertEquals(List.of("PUBLISH cascaded GO_LIVE: APPLIED", "SCHEDULE_RETRY reads DRAFT",
                        "SCHEDULE_RETRY cascaded SUSPEND: APPLIED"), seen, scenario);
                assertEquals(List.of("READY -SCHEDULE_RETRY-> RETRY_PENDING ACTION schedule retry at depth 0",
                        "DRAFT -SUSPEND-> SUSPENDED ACTION suspend at depth 1"), hops(outcome), scenario);
                assertEquals("ticket RETRY_PENDING after 1 write(s)", writtenTicket(ticket), scenario);
                assertEquals(new Written(ListingState.SUSPENDED, 1), written(listing), scenario);
                assertEquals(List.of(GO_LIVE_ACTION, SUSPEND_ACTION, SUSPENDED_HOOK), listing.calls, scenario);
            }
        }
    }

    private static Map<String, Function<TransitionContext<Ticket, TicketState, TicketChange>, ActionOutcome>>
            parentActions() {
        Map<String, Function<TransitionContext<Ticket, TicketState, TicketChange>, ActionOutcome>> parents =
                new LinkedHashMap<>();
        parents.put("the parent applies", (TransitionContext<Ticket, TicketState, TicketChange> ctx) ->
                ActionOutcome.ok());
        parents.put("the parent recovers", (TransitionContext<Ticket, TicketState, TicketChange> ctx) ->
                ActionOutcome.failed(PublicationFailures.Unavailable.class, PROVIDER_BUSY));
        parents.put("the parent aborts", (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
            throw new IllegalStateException("the ledger is closed");
        });
        return parents;
    }

    /** PUBLISH cascades GO_LIVE to {@code listing}, notes the routed failure it gets back, then runs {@code parent}. */
    private static GraphDefinition<Ticket, TicketState, TicketChange> ticketGraphWherePublishSeesThePeer(
            Listing listing, List<String> seen,
            Function<TransitionContext<Ticket, TicketState, TicketChange>, ActionOutcome> parent) {
        return tickets(
                (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> RecoveryFixtures.exampleRules(
                        publish.action(PUBLISH_ACTION,
                                (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                                    Outcome<Listing, ListingState, ListingChange> peer =
                                            ctx.cascade(LISTINGS, listing, ListingChange.GO_LIVE);
                                    Outcome.Failed<Listing, ListingState, ListingChange> failed =
                                            peer.asFailed().orElseThrow();
                                    seen.add(peer.code() + " " + failed.failureTransition() + " to " + failed.movedTo()
                                            + ", kind " + kindOf(failed)
                                            + ", " + failed.records().size() + " record(s)");
                                    return parent.apply(ctx);
                                })),
                (TransitionBuilder<Ticket, TicketState, TicketChange> retry) ->
                        retry.action(RETRY_ACTION, logsOnTicket(RETRY_ACTION)));
    }

    /**
     * A peer's routed failure is provisional. The listing's GO_LIVE returns the kind Rejected, its own rule takes
     * SUSPEND, and the cascade hands the parent action an Outcome.Failed that carries that kind. The suspension is
     * written only if the root commits it: when the parent applies, the listing ends SUSPENDED; when the parent then
     * fails with the kind Unavailable and recovers, or throws what nothing declares and aborts, the listing is never
     * written.
     */
    @Test
    void aPeersRoutedFailureIsProvisionalAndShowsItsKindToTheParent() {
        Map<String, Function<TransitionContext<Ticket, TicketState, TicketChange>, ActionOutcome>> parents =
                parentActions();
        List<End> ends = new ArrayList<>();
        for (Map.Entry<String, Function<TransitionContext<Ticket, TicketState, TicketChange>, ActionOutcome>> parent
                : parents.entrySet()) {
            Listing listing = new Listing(1);
            List<String> seen = new ArrayList<>();
            GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph =
                    ticketGraphWherePublishSeesThePeer(listing, seen, parent.getValue());
            GraphDefinition<Listing, ListingState, ListingChange> listingGraph = listings(
                    (TransitionContext<Listing, ListingState, ListingChange> ctx) ->
                            ActionOutcome.failed(PublicationFailures.Rejected.class, LISTING_REFUSED),
                    logsOnListing(SUSPEND_ACTION));
            try (MachineRegistry registry = registry(ticketGraph, listingGraph, 10)) {
                Ticket ticket = new Ticket(1);
                String end;
                try {
                    Outcome<Ticket, TicketState, TicketChange> outcome =
                            registry.of(RecoveryFixtures.KEY).execute(ticket, TicketChange.PUBLISH);
                    end = outcome.code() + " " + hops(outcome);
                } catch (TransitionAbortedException error) {
                    end = withCause(error);
                }
                ends.add(new End(parent.getKey() + ": saw " + seen + "; " + end + "; " + writtenTicket(ticket),
                        written(listing)));
            }
        }
        String saw = "saw [FAILURE_ROUTED SUSPEND to SUSPENDED, kind Rejected, 0 record(s)]";
        assertEquals(List.of(
                new End("the parent applies: " + saw + "; APPLIED [READY -PUBLISH-> PUBLISHED ACTION publish at depth"
                        + " 0, DRAFT -SUSPEND-> SUSPENDED ACTION suspend at depth 1]; ticket PUBLISHED after 1"
                        + " write(s)", new Written(ListingState.SUSPENDED, 1)),
                new End("the parent recovers: " + saw + "; FAILURE_ROUTED [READY -SCHEDULE_RETRY-> RETRY_PENDING"
                        + " ACTION schedule retry at depth 0]; ticket RETRY_PENDING after 1 write(s)", NEVER_WRITTEN),
                new End("the parent aborts: " + saw + "; TransitionAbortedException caused by IllegalStateException;"
                        + " ticket READY after 0 write(s)", NEVER_WRITTEN)), ends);
    }

    /**
     * A poisoned unit of work takes no recovery. The listing's GO_LIVE throws what nothing declares, which aborts the
     * peer and poisons the transaction; PUBLISH catches that abort, then returns the kind Unavailable, throws the type
     * a rule lists or throws the type its failsOn lists. Each ends the call with the abort it caught: SCHEDULE_RETRY
     * and the fallback never run, and nothing is written.
     */
    @Test
    void aPoisonedUnitOfWorkTakesNoRecovery() {
        Map<String, Function<TransitionContext<Ticket, TicketState, TicketChange>, ActionOutcome>> thenFails =
                failuresOfTheRule();
        thenFails.put("throws the failsOn type", (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
            throw new InvalidResponseException("unreadable answer");
        });
        List<End> ends = new ArrayList<>();
        List<End> expected = new ArrayList<>();
        for (Map.Entry<String, Function<TransitionContext<Ticket, TicketState, TicketChange>, ActionOutcome>> then
                : thenFails.entrySet()) {
            Listing listing = new Listing(1);
            AtomicReference<TransitionAbortedException> caught = new AtomicReference<>();
            GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = tickets(
                    (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> RecoveryFixtures.exampleRules(
                            publish.action(PUBLISH_ACTION,
                                    (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                                        ctx.entity().calls.add(PUBLISH_ACTION.value());
                                        try {
                                            ctx.cascade(LISTINGS, listing, ListingChange.GO_LIVE);
                                        } catch (TransitionAbortedException failure) {
                                            caught.set(failure);
                                        }
                                        return then.getValue().apply(ctx);
                                    })),
                    (TransitionBuilder<Ticket, TicketState, TicketChange> retry) ->
                            retry.action(RETRY_ACTION, logsOnTicket(RETRY_ACTION)));
            GraphDefinition<Listing, ListingState, ListingChange> listingGraph = listings(
                    (TransitionContext<Listing, ListingState, ListingChange> ctx) -> {
                        throw new IllegalStateException(LISTING_DOWN);
                    },
                    logsOnListing(SUSPEND_ACTION));
            try (MachineRegistry registry = registry(ticketGraph, listingGraph, 10)) {
                Ticket ticket = new Ticket(1);
                TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                        () -> registry.of(RecoveryFixtures.KEY).execute(ticket, TicketChange.PUBLISH));
                ends.add(new End(then.getKey() + ": "
                        + (error == caught.get() ? "the abort PUBLISH caught" : error) + causedBy(error.getCause())
                        + ", calls " + ticket.calls + "; " + writtenTicket(ticket), written(listing)));
                expected.add(new End(then.getKey() + ": the abort PUBLISH caught caused by IllegalStateException,"
                        + " calls [publish]; ticket READY after 0 write(s)", NEVER_WRITTEN));
            }
        }
        assertEquals(expected, ends);
    }

    /**
     * A CancellationException is an IllegalStateException, but no declared type accepts it. On a poisoned unit of
     * work, whether failsOn or a rule names IllegalStateException, PUBLISH throwing one ends in a new abort whose cause
     * is that very exception and whose message is composed from it, not in the poison; no route runs.
     */
    @Test
    void aCancellationUnderADeclaredIllegalStateExceptionAbortsAPoisonedUnitOfWorkWithoutTheRoute() {
        Map<String, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>> declarations =
                new LinkedHashMap<>();
        declarations.put("failsOn", (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> publish
                .failsOn(IllegalStateException.class).onFailure(TicketChange.MARK_INTEGRATION_FAILED));
        declarations.put("a rule", (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> publish
                .recover(PublicationFailures.Unavailable.class, TicketChange.SCHEDULE_RETRY,
                        IllegalStateException.class));
        List<End> ends = new ArrayList<>();
        List<End> expected = new ArrayList<>();
        for (Map.Entry<String, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>> declaration
                : declarations.entrySet()) {
            Listing listing = new Listing(1);
            AtomicReference<TransitionAbortedException> poison = new AtomicReference<>();
            CancellationException cancelled = new CancellationException("cancelled by the adapter");
            GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = tickets(
                    (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> declaration.getValue().apply(
                            publish.action(PUBLISH_ACTION,
                                    (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                                        ctx.entity().calls.add(PUBLISH_ACTION.value());
                                        try {
                                            ctx.cascade(LISTINGS, listing, ListingChange.GO_LIVE);
                                        } catch (TransitionAbortedException failure) {
                                            poison.set(failure);
                                        }
                                        throw cancelled;
                                    })),
                    (TransitionBuilder<Ticket, TicketState, TicketChange> retry) ->
                            retry.action(RETRY_ACTION, logsOnTicket(RETRY_ACTION)));
            GraphDefinition<Listing, ListingState, ListingChange> listingGraph = listings(
                    (TransitionContext<Listing, ListingState, ListingChange> ctx) -> {
                        throw new IllegalStateException(LISTING_DOWN);
                    },
                    logsOnListing(SUSPEND_ACTION));
            try (MachineRegistry registry = registry(ticketGraph, listingGraph, 10)) {
                Ticket ticket = new Ticket(1);
                TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                        () -> registry.of(RecoveryFixtures.KEY).execute(ticket, TicketChange.PUBLISH));
                assertInstanceOf(TransitionAbortedException.class, poison.get(), declaration.getKey());
                ends.add(new End(declaration.getKey() + ": " + (error == poison.get() ? THE_POISON : "a new abort")
                        + ", cause is the thrown exception " + (error.getCause() == cancelled)
                        + ", message names it " + error.getMessage().contains(cancelled.getMessage())
                        + ", calls " + ticket.calls + "; " + writtenTicket(ticket), written(listing)));
                expected.add(new End(declaration.getKey() + ": a new abort, cause is the thrown exception true, message"
                        + " names it true, calls [publish]; ticket READY after 0 write(s)", NEVER_WRITTEN));
            }
        }
        assertEquals(expected, ends);
    }

    /**
     * Catches the abort of a cascade into a listing whose action throws, hands it to {@code caught}, and returns.
     * The listing graph that fails is built by {@link #failingListings()}.
     */
    private static void cascadeAndCatch(TransitionContext<Ticket, TicketState, TicketChange> ctx, Listing listing,
                                        AtomicReference<TransitionAbortedException> caught) {
        try {
            ctx.cascade(LISTINGS, listing, ListingChange.GO_LIVE);
        } catch (TransitionAbortedException failure) {
            caught.set(failure);
        }
    }

    /** A listing graph whose GO_LIVE action throws what nothing declares. */
    private static GraphDefinition<Listing, ListingState, ListingChange> failingListings() {
        return listings((TransitionContext<Listing, ListingState, ListingChange> ctx) -> {
            throw new IllegalStateException(LISTING_DOWN);
        }, logsOnListing(SUSPEND_ACTION));
    }

    /**
     * The action of PUBLISH catches the abort of a failed cascade, which poisons the unit of work, and then ends in an
     * abort of the engine's own: it returns null, it returns a null stage, or its stage never completes within the
     * edge's timeout. On a poisoned unit of work the call throws the very poison; no route runs, nothing is written,
     * and the action's journal entry is THREW.
     */
    @Test
    void theEnginesOwnAbortOfAnActionStepEndsAPoisonedUnitOfWorkInThePoison() {
        Map<String, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>> endings =
                new LinkedHashMap<>();
        AtomicReference<TransitionAbortedException> caught = new AtomicReference<>();
        AtomicReference<Listing> listingRef = new AtomicReference<>();
        endings.put("a sync action returns null", (TransitionBuilder<Ticket, TicketState, TicketChange> publish) ->
                publish.action(PUBLISH_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                    ctx.entity().calls.add(PUBLISH_ACTION.value());
                    cascadeAndCatch(ctx, listingRef.get(), caught);
                    return null;
                }));
        endings.put("an async action returns a null stage",
                (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> publish.asyncAction(
                                PUBLISH_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                            ctx.entity().calls.add(PUBLISH_ACTION.value());
                            cascadeAndCatch(ctx, listingRef.get(), caught);
                            return null;
                        }));
        endings.put("an async stage times out",
                (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> publish.asyncAction(
                                PUBLISH_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                            ctx.entity().calls.add(PUBLISH_ACTION.value());
                            cascadeAndCatch(ctx, listingRef.get(), caught);
                            return new CompletableFuture<ActionOutcome>();
                        }).timeout(Duration.ofMillis(50)));
        List<End> ends = new ArrayList<>();
        List<End> expected = new ArrayList<>();
        for (Map.Entry<String, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>> ending
                : endings.entrySet()) {
            caught.set(null);
            Listing listing = new Listing(1);
            listingRef.set(listing);
            GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = tickets(
                    (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> RecoveryFixtures.exampleRules(
                            ending.getValue().apply(publish)),
                    (TransitionBuilder<Ticket, TicketState, TicketChange> retry) ->
                            retry.action(RETRY_ACTION, logsOnTicket(RETRY_ACTION)));
            try (MachineRegistry registry = registry(ticketGraph, failingListings(), 10)) {
                Ticket ticket = new Ticket(1);
                TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                        () -> registry.of(RecoveryFixtures.KEY).execute(ticket, TicketChange.PUBLISH), ending.getKey());
                ends.add(new End(ending.getKey() + ": the poison " + (error == caught.get()) + ", calls " + ticket.calls
                        + "; " + writtenTicket(ticket) + "; journal " + ActionEnd.of(error.journal()),
                        written(listing)));
                expected.add(new End(ending.getKey() + ": the poison true, calls [publish]; ticket READY after 0"
                        + " write(s); journal [publish THREW, go live THREW]", NEVER_WRITTEN));
            }
        }
        assertEquals(expected, ends);
    }

    /**
     * A recovery action cascades into a failing peer, catches the abort and returns null: the call ends in that
     * abort, the poison, and not in an abort of the recovery action's null outcome.
     */
    @Test
    void aRecoveryActionThatReturnsNullOnAPoisonedUnitOfWorkEndsInThePoison() {
        Listing listing = new Listing(1);
        AtomicReference<TransitionAbortedException> caught = new AtomicReference<>();
        GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = tickets(unavailable(),
                (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry
                        .action(RETRY_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                            ctx.entity().calls.add(RETRY_ACTION.value());
                            cascadeAndCatch(ctx, listing, caught);
                            return null;
                        }));
        try (MachineRegistry registry = registry(ticketGraph, failingListings(), 10)) {
            Ticket ticket = new Ticket(1);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(RecoveryFixtures.KEY).execute(ticket, TicketChange.PUBLISH));
            assertInstanceOf(TransitionAbortedException.class, caught.get());
            assertSame(caught.get(), error);
            assertEquals(logged(PUBLISH_ACTION, RETRY_ACTION), ticket.calls);
            assertEquals(new End("ticket READY after 0 write(s)", NEVER_WRITTEN),
                    new End(writtenTicket(ticket), written(listing)));
            assertEquals(List.of(ActionEnd.failed(PUBLISH_ACTION), ActionEnd.threw(RETRY_ACTION),
                    ActionEnd.threw(GO_LIVE_ACTION)), ActionEnd.of(error.journal()));
        }
    }

    /** Without a poison, a null outcome still ends in the engine's own abort, whose message names it. */
    @Test
    void aNullOutcomeOnAnUnpoisonedUnitOfWorkStillEndsInTheEnginesOwnAbort() {
        GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = tickets(
                (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> publish.action(PUBLISH_ACTION,
                        (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> null),
                (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry);
        try (MachineRegistry registry = registry(ticketGraph, failingListings(), 10)) {
            Ticket ticket = new Ticket(1);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(RecoveryFixtures.KEY).execute(ticket, TicketChange.PUBLISH));
            assertTrue(error.getMessage().contains("the action publish returned null"), error.getMessage());
            assertEquals(List.of(ActionEnd.threw(PUBLISH_ACTION)), ActionEnd.of(error.journal()));
        }
    }

    /**
     * A depth-1 action catches the abort of a failed depth-2 cascade and returns null. The step of the depth-1 action
     * ends in the poison, which the root action catches: it is the very abort of the depth-2 cascade.
     */
    @Test
    void aNestedActionThatReturnsNullOnAPoisonedUnitOfWorkHandsTheRootThePoison() {
        Listing listing = new Listing(1);
        Ticket root = new Ticket(ROOT.id());
        Ticket peer = new Ticket(PEER.id());
        AtomicReference<TransitionAbortedException> deep = new AtomicReference<>();
        AtomicReference<TransitionAbortedException> atRoot = new AtomicReference<>();
        GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = tickets(
                (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> publish.action(PUBLISH_ACTION,
                        (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                            ctx.entity().calls.add(PUBLISH_ACTION.value());
                            if (ctx.entity() == peer) {
                                cascadeAndCatch(ctx, listing, deep);
                                return null;
                            }
                            try {
                                ctx.cascade(RecoveryFixtures.KEY, peer, TicketChange.PUBLISH);
                            } catch (TransitionAbortedException failure) {
                                atRoot.set(failure);
                            }
                            return ActionOutcome.ok();
                        }),
                (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry);
        try (MachineRegistry registry = registry(ticketGraph, failingListings(), 10)) {
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(RecoveryFixtures.KEY).execute(root, TicketChange.PUBLISH));
            assertInstanceOf(TransitionAbortedException.class, deep.get());
            assertSame(deep.get(), atRoot.get());
            assertSame(deep.get(), error);
            assertEquals(logged(PUBLISH_ACTION), root.calls);
            assertEquals(logged(PUBLISH_ACTION), peer.calls);
            assertEquals(0, root.stateWrites + peer.stateWrites + listing.stateWrites);
        }
    }

    /**
     * Under COLLECT, a peer whose action catches the abort of a failed cascade and returns null ends in the poison,
     * which COLLECT collects as that element's error; the other peer still runs. The root catches the aggregate,
     * whose only error is the very abort the peer caught, and nothing is written.
     */
    @Test
    void collectGathersThePoisonTheNullReturningPeerEndsInAndRunsTheOtherPeer() {
        Listing listing = new Listing(1);
        Ticket root = new Ticket(ROOT.id());
        Ticket p1 = new Ticket(11);
        Ticket p2 = new Ticket(12);
        AtomicReference<TransitionAbortedException> caught = new AtomicReference<>();
        AtomicReference<CascadeException> aggregate = new AtomicReference<>();
        GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = tickets(
                (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> publish.action(PUBLISH_ACTION,
                        (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                            ctx.entity().calls.add(PUBLISH_ACTION.value());
                            if (ctx.entity() == p1) {
                                cascadeAndCatch(ctx, listing, caught);
                                return null;
                            }
                            if (ctx.entity() == root) {
                                try {
                                    ctx.cascadeAll(RecoveryFixtures.KEY, List.of(p1, p2), TicketChange.PUBLISH,
                                            CascadePolicy.COLLECT);
                                } catch (CascadeException failure) {
                                    aggregate.set(failure);
                                }
                            }
                            return ActionOutcome.ok();
                        }),
                (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry);
        try (MachineRegistry registry = registry(ticketGraph, failingListings(), 10)) {
            String scenario = "COLLECT with a null-returning peer on a poisoned unit of work";
            CascadeException error = assertThrows(CascadeException.class,
                    () -> registry.of(RecoveryFixtures.KEY).execute(root, TicketChange.PUBLISH), scenario);
            assertSame(aggregate.get(), error, scenario + ": the call ends with the aggregate");
            assertEquals(1, error.errors().size(), scenario + ": one error is collected");
            assertSame(caught.get(), error.errors().get(0), scenario + ": the error is the abort the peer caught");
            assertTrue(p2.calls.contains(PUBLISH_ACTION.value()),
                    scenario + ": the second peer ran, calls " + p2.calls);
            assertEquals(0, root.stateWrites + p1.stateWrites + p2.stateWrites + listing.stateWrites,
                    scenario + ": nothing is written");
        }
    }

    /**
     * Under COLLECT, a peer that cascades into an unregistered machine poisons through a wrapper of a failure that
     * is not a failure of the call; it catches that abort and returns null, so its step ends in that very abort.
     * COLLECT stops: the second peer never runs and the root receives the very abort the first peer caught.
     */
    @Test
    void collectStopsWhenThePeerPoisonsThroughAnUnregisteredMachine() {
        MachineKey<Listing, TicketState, TicketChange> unregistered =
                MachineKey.of(Listing.class, TicketState.class, TicketChange.class);
        Listing listing = new Listing(1);
        Ticket root = new Ticket(ROOT.id());
        Ticket p1 = new Ticket(11);
        Ticket p2 = new Ticket(12);
        AtomicReference<TransitionAbortedException> caught = new AtomicReference<>();
        AtomicReference<TransitionAbortedException> atRoot = new AtomicReference<>();
        GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = tickets(
                (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> publish.action(PUBLISH_ACTION,
                        (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                            ctx.entity().calls.add(PUBLISH_ACTION.value());
                            if (ctx.entity() == p1) {
                                try {
                                    ctx.cascade(unregistered, listing, TicketChange.PUBLISH);
                                } catch (TransitionAbortedException failure) {
                                    caught.set(failure);
                                }
                                return null;
                            }
                            if (ctx.entity() == root) {
                                try {
                                    ctx.cascadeAll(RecoveryFixtures.KEY, List.of(p1, p2), TicketChange.PUBLISH,
                                            CascadePolicy.COLLECT);
                                } catch (TransitionAbortedException failure) {
                                    atRoot.set(failure);
                                }
                            }
                            return ActionOutcome.ok();
                        }),
                (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry);
        try (MachineRegistry registry = registry(ticketGraph, failingListings(), 10)) {
            String scenario = "COLLECT with a peer that cascades into an unregistered machine";
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> registry.of(RecoveryFixtures.KEY).execute(root, TicketChange.PUBLISH), scenario);
            assertTrue(caught.get() != null, scenario + ": the first peer caught an abort");
            assertSame(caught.get(), atRoot.get(), scenario + ": the root receives the very abort the peer caught");
            assertSame(caught.get(), error, scenario + ": the call ends with that abort");
            assertTrue(p2.calls.isEmpty(), scenario + ": the second peer never ran, calls " + p2.calls);
            assertEquals(0, root.stateWrites + p1.stateWrites + p2.stateWrites + listing.stateWrites,
                    scenario + ": nothing is written");
        }
    }

    /**
     * A recovery's cascade fails: SCHEDULE_RETRY cascades GO_LIVE to a listing whose action throws what nothing
     * declares. Whether the recovery lets that abort through, catches it and succeeds, or catches it and returns a
     * failure its own rule lists, the call ends with that very abort; no other route runs and nothing is written.
     */
    @Test
    void aRecoveryWhoseCascadeFailsEndsTheCallWithThatFailure() {
        Map<String, Function<TransitionAbortedException, ActionOutcome>> recoveries = new LinkedHashMap<>();
        recoveries.put("lets it through", (TransitionAbortedException failure) -> {
            throw failure;
        });
        recoveries.put("catches it and succeeds", (TransitionAbortedException failure) -> ActionOutcome.ok());
        recoveries.put("catches it and fails", (TransitionAbortedException failure) ->
                ActionOutcome.failed(PublicationFailures.Rejected.class, RETRY_REFUSED));
        List<End> ends = new ArrayList<>();
        List<End> expected = new ArrayList<>();
        for (Map.Entry<String, Function<TransitionAbortedException, ActionOutcome>> recovery
                : recoveries.entrySet()) {
            Listing listing = new Listing(1);
            AtomicReference<TransitionAbortedException> received = new AtomicReference<>();
            GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = tickets(unavailable(),
                    (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry
                            .action(RETRY_ACTION,
                                    (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                                        ctx.entity().calls.add(RETRY_ACTION.value());
                                        try {
                                            ctx.cascade(LISTINGS, listing, ListingChange.GO_LIVE);
                                        } catch (TransitionAbortedException failure) {
                                            received.set(failure);
                                            return recovery.getValue().apply(failure);
                                        }
                                        return ActionOutcome.ok();
                                    })
                            .recover(PublicationFailures.Rejected.class, TicketChange.RECORD_REJECTION)
                            .onFailure(TicketChange.MARK_INTEGRATION_FAILED));
            GraphDefinition<Listing, ListingState, ListingChange> listingGraph = listings(
                    (TransitionContext<Listing, ListingState, ListingChange> ctx) -> {
                        throw new IllegalStateException(LISTING_DOWN);
                    },
                    logsOnListing(SUSPEND_ACTION));
            try (MachineRegistry registry = registry(ticketGraph, listingGraph, 10)) {
                Ticket ticket = new Ticket(1);
                TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                        () -> registry.of(RecoveryFixtures.KEY).execute(ticket, TicketChange.PUBLISH));
                ends.add(new End(recovery.getKey() + ": "
                        + (error == received.get() ? "the cascade's abort" : error) + causedBy(error.getCause())
                        + ", calls " + ticket.calls + "; " + writtenTicket(ticket), written(listing)));
                expected.add(new End(recovery.getKey() + ": the cascade's abort caused by IllegalStateException,"
                        + " calls [publish, schedule retry]; ticket READY after 0 write(s)", NEVER_WRITTEN));
            }
        }
        assertEquals(expected, ends);
    }

    /**
     * A recovery's cascades are bounded by the depth limit. With maxCascadeDepth 1, SCHEDULE_RETRY cascades GO_LIVE
     * to a listing, whose action cascades GO_LIVE to another one, a level too deep: the call ends with the depth
     * error, the deeper listing never runs, and nothing is written.
     */
    @Test
    void aRecoveryCascadeIsBoundedByTheDepthLimit() {
        Listing listing = new Listing(1);
        Listing deeper = new Listing(2);
        GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = tickets(unavailable(),
                (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry
                        .action(RETRY_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                            ctx.entity().calls.add(RETRY_ACTION.value());
                            ctx.cascade(LISTINGS, listing, ListingChange.GO_LIVE);
                            return ActionOutcome.ok();
                        }));
        GraphDefinition<Listing, ListingState, ListingChange> listingGraph = listings(
                (TransitionContext<Listing, ListingState, ListingChange> ctx) -> {
                    ctx.entity().calls.add(GO_LIVE_ACTION);
                    if (ctx.entity() == listing) {
                        ctx.cascade(LISTINGS, deeper, ListingChange.GO_LIVE);
                    }
                    return ActionOutcome.ok();
                },
                logsOnListing(SUSPEND_ACTION));
        try (MachineRegistry registry = registry(ticketGraph, listingGraph, 1)) {
            Ticket ticket = new Ticket(1);
            CascadeDepthExceededException error = assertThrows(CascadeDepthExceededException.class,
                    () -> registry.of(RecoveryFixtures.KEY).execute(ticket, TicketChange.PUBLISH));
            assertEquals(1, error.maxDepth());
            assertEquals(List.of(ActionEnd.failed(PUBLISH_ACTION), ActionEnd.threw(RETRY_ACTION),
                    ActionEnd.threw(GO_LIVE_ACTION)), ActionEnd.of(error.journal()));
            assertEquals(logged(PUBLISH_ACTION, RETRY_ACTION), ticket.calls);
            assertEquals(List.of(GO_LIVE_ACTION), listing.calls);
            assertEquals(List.of(), deeper.calls);
            assertEquals("ticket READY after 0 write(s)", writtenTicket(ticket));
            assertEquals(NEVER_WRITTEN, written(listing));
            assertEquals(NEVER_WRITTEN, written(deeper));
        }
    }

    /**
     * SCHEDULE_RETRY suspends {@code first}, {@code failing} and {@code last} with COLLECT; once the aggregate arrives
     * it notes what a peer view taken before the cascade reads of those and of {@code touched}, and it lets the
     * aggregate through when {@code response} says so.
     */
    private static GraphDefinition<Ticket, TicketState, TicketChange> ticketGraphWhoseRetryCollects(
            Listing first, Listing failing, Listing last, Listing touched, List<String> seen,
            AtomicReference<CascadeException> aggregate, RecoveryResponse response) {
        return tickets(unavailable(),
                (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry
                        .action(RETRY_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                            PeerView<Listing, ListingState, ListingChange> view = ctx.peer(LISTINGS);
                            try {
                                ctx.cascadeAll(LISTINGS, List.of(first, failing, last), ListingChange.SUSPEND,
                                        CascadePolicy.COLLECT);
                            } catch (CascadeException failure) {
                                aggregate.set(failure);
                                for (Listing listing : List.of(first, failing, last, touched)) {
                                    seen.add(listing.id + " " + view.stateOf(listing));
                                }
                                if (response == RecoveryResponse.LETS_IT_THROUGH) {
                                    throw failure;
                                }
                            }
                            return ActionOutcome.ok();
                        }));
    }

    /** SUSPEND notes its call, and on {@code failing} it puts {@code touched} live and then throws. */
    private static GraphDefinition<Listing, ListingState, ListingChange> listingGraphWhoseSuspendCascades(
            Listing failing, Listing touched) {
        return listings(logsOnListing(GO_LIVE_ACTION),
                (TransitionContext<Listing, ListingState, ListingChange> ctx) -> {
                    ctx.entity().calls.add(SUSPEND_ACTION);
                    if (ctx.entity() == failing) {
                        ctx.cascade(LISTINGS, touched, ListingChange.GO_LIVE);
                        throw new IllegalStateException("the listing cannot be suspended");
                    }
                    return ActionOutcome.ok();
                });
    }

    /**
     * COLLECT inside a recovery keeps its savepoints and its poison. SCHEDULE_RETRY suspends three listings with
     * COLLECT; the second one's action puts a fourth listing live and then throws. COLLECT rolls back that element,
     * the fourth listing's hop included, keeps the other two, and ends in a CascadeException that poisons the
     * transaction: a peer view taken before the cascade reads exactly that. Whether the recovery lets the aggregate
     * through or catches it and succeeds, the call ends with it, and nothing is written.
     */
    @Test
    void aRecoveryCascadeUnderCollectRollsBackEachFailedElementAndPoisons() {
        for (RecoveryResponse response : RecoveryResponse.values()) {
            Listing first = new Listing(FIRST.id());
            Listing failing = new Listing(FAILING.id());
            Listing last = new Listing(LAST.id());
            Listing touched = new Listing("touched");
            List<String> seen = new ArrayList<>();
            AtomicReference<CascadeException> aggregate = new AtomicReference<>();
            GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = ticketGraphWhoseRetryCollects(
                    first, failing, last, touched, seen, aggregate, response);
            GraphDefinition<Listing, ListingState, ListingChange> listingGraph = listingGraphWhoseSuspendCascades(
                    failing, touched);
            try (MachineRegistry registry = registry(ticketGraph, listingGraph, 10)) {
                Ticket ticket = new Ticket(1);
                String scenario = response.label;
                CascadeException error = assertThrows(CascadeException.class,
                        () -> registry.of(RecoveryFixtures.KEY).execute(ticket, TicketChange.PUBLISH), scenario);
                assertSame(aggregate.get(), error, scenario);
                assertEquals(1, error.errors().size(), scenario);
                assertInstanceOf(IllegalStateException.class, error.errors().get(0).getCause(), scenario);
                assertEquals(List.of("first SUSPENDED", "failing DRAFT", "last SUSPENDED", "touched DRAFT"), seen,
                        scenario);
                assertEquals("ticket READY after 0 write(s)", writtenTicket(ticket), scenario);
                assertEquals(Collections.nCopies(4, NEVER_WRITTEN),
                        List.of(written(first), written(failing), written(last), written(touched)), scenario);
                assertEquals(List.of(SUSPEND_ACTION), first.calls, scenario);
                assertEquals(List.of(GO_LIVE_ACTION), touched.calls, scenario);
            }
        }
    }

    /**
     * COLLECT inside a recovery hands it the peers' routed failures with their kind, and commits them with the root.
     * SCHEDULE_RETRY puts two listings live with COLLECT; the second returns the kind Rejected and its rule suspends
     * it. The recovery sees an applied outcome and a routed one of the kind Rejected, and the call commits the
     * recovery, the first listing live and the second suspended.
     */
    @Test
    void aRecoveryCascadeUnderCollectSeesThePeersRoutedFailureWithItsKind() {
        Listing accepted = new Listing("accepted");
        Listing refused = new Listing(REFUSED.id());
        List<String> seen = new ArrayList<>();
        GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = tickets(unavailable(),
                (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry
                        .action(RETRY_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                            for (Outcome<Listing, ListingState, ListingChange> outcome : ctx.cascadeAll(LISTINGS,
                                    List.of(accepted, refused), ListingChange.GO_LIVE, CascadePolicy.COLLECT)) {
                                Optional<Class<? extends FailureKind>> kind = outcome.asFailed().flatMap(
                                        (Outcome.Failed<Listing, ListingState, ListingChange> failed) ->
                                                failed.failureKind());
                                seen.add(outcome.entity().id + " " + outcome.code() + " "
                                        + kind.map(Class::getSimpleName).orElse("without kind"));
                            }
                            return ActionOutcome.ok();
                        }));
        GraphDefinition<Listing, ListingState, ListingChange> listingGraph = listings(
                (TransitionContext<Listing, ListingState, ListingChange> ctx) -> {
                    ctx.entity().calls.add(GO_LIVE_ACTION);
                    return ctx.entity() == refused
                            ? ActionOutcome.failed(PublicationFailures.Rejected.class, LISTING_REFUSED)
                            : ActionOutcome.ok();
                },
                logsOnListing(SUSPEND_ACTION));
        try (MachineRegistry registry = registry(ticketGraph, listingGraph, 10)) {
            Ticket ticket = new Ticket(1);
            Outcome<Ticket, TicketState, TicketChange> outcome =
                    registry.of(RecoveryFixtures.KEY).execute(ticket, TicketChange.PUBLISH);
            assertEquals(List.of("accepted APPLIED without kind", "refused FAILURE_ROUTED Rejected"), seen);
            assertEquals(List.of("READY -SCHEDULE_RETRY-> RETRY_PENDING ACTION schedule retry at depth 0",
                    "DRAFT -GO_LIVE-> LIVE ACTION go live at depth 1",
                    "DRAFT -SUSPEND-> SUSPENDED ACTION suspend at depth 1"), hops(outcome));
            assertEquals("ticket RETRY_PENDING after 1 write(s)", writtenTicket(ticket));
            assertEquals(new Written(ListingState.LIVE, 1), written(accepted));
            assertEquals(new Written(ListingState.SUSPENDED, 1), written(refused));
            assertEquals(List.of(GO_LIVE_ACTION, WENT_LIVE_HOOK), accepted.calls);
            assertEquals(List.of(GO_LIVE_ACTION, SUSPEND_ACTION, SUSPENDED_HOOK), refused.calls);
        }
    }

    /**
     * Review Focus 2: a recovery that cascades back into the ticket already in flight is a cycle. SCHEDULE_RETRY
     * recovers PUBLISH and asks to PUBLISH its own ticket again; whether it lets the cycle through or catches it and
     * succeeds, the call ends with that cycle, which names SCHEDULE_RETRY as the transition in flight. No other route
     * runs, PUBLISH's fallback included, and nothing is written.
     */
    @Test
    void aRecoveryThatCascadesBackIntoItsTicketAbortsAsACycle() {
        for (RecoveryResponse response : RecoveryResponse.values()) {
            AtomicReference<CascadeCycleException> cycle = new AtomicReference<>();
            GraphDefinition<Ticket, TicketState, TicketChange> ticketGraph = tickets(unavailable(),
                    (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry
                            .action(RETRY_ACTION,
                                    (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                                        ctx.entity().calls.add(RETRY_ACTION.value());
                                        try {
                                            ctx.cascade(RecoveryFixtures.KEY, ctx.entity(), TicketChange.PUBLISH);
                                        } catch (CascadeCycleException failure) {
                                            cycle.set(failure);
                                            if (response == RecoveryResponse.LETS_IT_THROUGH) {
                                                throw failure;
                                            }
                                        }
                                        return ActionOutcome.ok();
                                    }));
            try (MachineRegistry registry = registry(ticketGraph,
                    listings(logsOnListing(GO_LIVE_ACTION), logsOnListing(SUSPEND_ACTION)), 10)) {
                Ticket ticket = new Ticket(1);
                String scenario = response.label;
                CascadeCycleException error = assertThrows(CascadeCycleException.class,
                        () -> registry.of(RecoveryFixtures.KEY).execute(ticket, TicketChange.PUBLISH), scenario);
                assertSame(cycle.get(), error, scenario);
                assertEquals(TicketChange.SCHEDULE_RETRY, error.inFlightTransition(), scenario);
                assertEquals(TicketChange.PUBLISH, error.requestedTransition(), scenario);
                assertEquals(Collections.nCopies(2, new CascadeStep(RecoveryFixtures.KEY, Optional.of("T-1"))),
                        error.route(), scenario);
                assertEquals(List.of(ActionEnd.failed(PUBLISH_ACTION), ActionEnd.threw(RETRY_ACTION)),
                        ActionEnd.of(error.journal()), scenario);
                assertEquals(logged(PUBLISH_ACTION, RETRY_ACTION), ticket.calls, scenario);
                assertEquals("ticket READY after 0 write(s)", writtenTicket(ticket), scenario);
            }
        }
    }
}
