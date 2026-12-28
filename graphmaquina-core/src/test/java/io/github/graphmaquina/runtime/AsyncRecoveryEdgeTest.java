package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.RecoveryFixtures.PUBLISH_ACTION;
import static io.github.graphmaquina.fixtures.RecoveryFixtures.hops;
import static io.github.graphmaquina.fixtures.RecoveryFixtures.unavailable;
import static io.github.graphmaquina.runtime.GivenReasons.RETRY_REFUSED;
import static io.github.graphmaquina.runtime.GivenReasons.SCHEDULER_DOWN;
import static io.github.graphmaquina.runtime.Publications.CONTENT_REFUSED;
import static io.github.graphmaquina.runtime.Publications.PROVIDER_DOWN;
import static io.github.graphmaquina.runtime.Publications.REJECTION_ACTION;
import static io.github.graphmaquina.runtime.Publications.RETRY_ACTION;
import static io.github.graphmaquina.runtime.Publications.afterWrites;
import static io.github.graphmaquina.runtime.Publications.logged;
import static io.github.graphmaquina.runtime.Publications.writtenTicket;
import static io.github.graphmaquina.runtime.Role.PEER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CommitContext;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.OutcomeCode;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.fixtures.RecoveryFixtures;
import io.github.graphmaquina.fixtures.RecoveryFixtures.ProviderRejectedException;
import io.github.graphmaquina.fixtures.RecoveryFixtures.PublicationFailures;
import io.github.graphmaquina.fixtures.RecoveryFixtures.ServiceUnavailableException;
import io.github.graphmaquina.fixtures.RecoveryFixtures.Ticket;
import io.github.graphmaquina.fixtures.RecoveryFixtures.TicketChange;
import io.github.graphmaquina.fixtures.RecoveryFixtures.TicketState;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.HookName;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * The recovery on the asynchronous paths, once a route is selected (see {@link AsyncRecoveryTest}). A recovery waits
 * under the root's budget and under its own timeout. A recovery edge runs as declared: as a move or an action, without
 * its guards, with its own hook, and without chaining when it fails; a recovery that throws, or that the engine
 * aborts, keeps the exception that selected it as suppressed. Each test has an independent preemptive watchdog and
 * finally cleanup of pending stages, facade calls and test-owned workers.
 */
class AsyncRecoveryEdgeTest extends AsyncRecoveryHarness {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        NO_RETRY_BUDGET_LEFT("no retry budget left");

        private final String text;
    }

    /** What the provider says when it refuses the action of SCHEDULE_RETRY. */
    private static final String RETRIES_REFUSED = "the provider refuses retries";

    /** What the abort of a SCHEDULE_RETRY whose action gave no outcome says. */
    private static final String RETRY_RETURNED_NULL = "the action schedule retry returned null";

    /** Whether an edge runs its action on the thread of the call or on a stage. */
    private enum ActionMode { SYNC, ASYNC }

    /** What the action of SCHEDULE_RETRY does for the engine to abort its step, with what that abort says. */
    @RequiredArgsConstructor
    private enum EngineAbort {
        NULL_OUTCOME(RETRY_RETURNED_NULL),
        NULL_STAGE("the action schedule retry returned a null stage"),
        STAGE_OF_NULL(RETRY_RETURNED_NULL),
        PENDING_STAGE("waiting for the action schedule retry timed out");

        private final String messageText;
    }

    /** What the action of SCHEDULE_RETRY does to fail, as a scenario calls it. */
    @RequiredArgsConstructor
    private enum RetryFault {
        RETURNED("returns a failure"), THROWN("throws"), TIMED_OUT("times out");

        private final String label;
    }

    /**
     * A recovery waits under the root's budget. Its stage stays pending, its own timeout is an hour, and the root may
     * wait 300 ms in all: only the root's deadline can end the call before the test stops waiting.
     */
    @Test
    void aRecoveryWaitsUnderTheRootBudget() throws Exception {
        bounded(() -> {
            assertTheRecoveryWaitEndsInATimeout(Duration.ofMillis(300), Duration.ofHours(1));
        });
    }

    /**
     * A recovery honours its own shorter timeout. Its stage stays pending, its own timeout is 200 ms, and the root may
     * wait an hour: only the recovery's own deadline can end the call before the test stops waiting.
     */
    @Test
    void aRecoveryHonoursItsOwnShorterTimeout() throws Exception {
        bounded(() -> {
            assertTheRecoveryWaitEndsInATimeout(Duration.ofHours(1), Duration.ofMillis(200));
        });
    }

    /**
     * PUBLISH returns the kind Unavailable, whose rule selects SCHEDULE_RETRY, an asynchronous recovery whose stage
     * stays pending under {@code recoveryTimeout}, in a machine whose roots wait {@code rootBudget} in all. One of the
     * two is far shorter than the test's own wait and the other far longer, so the call ends by the shorter one: an
     * abort in the recovery's wait, caused by a TimeoutException, with nothing written and the recovery's stage left
     * running. Completing that stage afterwards writes nothing either.
     */
    private void assertTheRecoveryWaitEndsInATimeout(Duration rootBudget, Duration recoveryTimeout)
            throws Exception {
        CompletableFuture<ActionOutcome> retry = pending();
        StateMachine<Ticket, TicketState, TicketChange> machine = machine(tickets(
                unavailable(),
                (TransitionBuilder<Ticket, TicketState, TicketChange> edge) -> edge
                        .asyncAction(RETRY_ACTION,
                                (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                                    ctx.entity().calls.add(RETRY_ACTION.value());
                                    return retry;
                                })
                        .timeout(recoveryTimeout)), rootBudget);
        Ticket ticket = new Ticket(1);
        try {
            CompletableFuture<Outcome<Ticket, TicketState, TicketChange>> call =
                    start(machine, ticket);
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> call.get(WAIT_SECONDS, TimeUnit.SECONDS));
            TransitionAbortedException error = assertInstanceOf(TransitionAbortedException.class, failure.getCause());
            assertInstanceOf(TimeoutException.class, error.getCause());
            assertEquals(Optional.of(TicketChange.SCHEDULE_RETRY), error.transition());
            assertEquals(Optional.of(RETRY_ACTION), error.action());
            assertEquals(List.of(ActionEnd.failed(PUBLISH_ACTION), ActionEnd.threw(RETRY_ACTION)),
                    ActionEnd.of(error.journal()));
            assertEquals(logged(PUBLISH_ACTION, RETRY_ACTION), ticket.calls);
            assertEquals(TicketState.READY, ticket.state);
            assertEquals(0, ticket.stateWrites);
            assertFalse(retry.isDone(), "the engine completed or cancelled the recovery's stage");
        } finally {
            retry.complete(ActionOutcome.ok());
        }
        assertEquals(TicketState.READY, ticket.state);
        assertEquals(0, ticket.stateWrites);
    }

    /**
     * A move recovers: the stage completes with the kind Rejected, and RECORD_REJECTION, a plain move in the fixture,
     * commits as the only hop. The failed PUBLISH leaves no hop behind.
     */
    @Test
    void aMoveRecoveryCommitsOnlyItsOwnHop() throws Exception {
        bounded(() -> {
            StateMachine<Ticket, TicketState, TicketChange> machine = machine(
                    RecoveryFixtures.exampleAsyncGraph((TransitionContext<Ticket, TicketState, TicketChange> ctx) ->
                            CompletableFuture.completedFuture(
                                    ActionOutcome.failed(PublicationFailures.Rejected.class, CONTENT_REFUSED))));
            Ticket ticket = new Ticket(1);
            Outcome<Ticket, TicketState, TicketChange> outcome = viaFacade(machine, ticket);
            assertEquals("FAILURE_ROUTED RECORD_REJECTION to REJECTED_BY_PROVIDER, kind Rejected, no cause;"
                    + " ticket REJECTED_BY_PROVIDER after 1 write(s)", routed(ticket, null, outcome));
            assertEquals(List.of("READY -RECORD_REJECTION-> REJECTED_BY_PROVIDER MOVE no action at depth 0"),
                    hops(outcome));
        });
    }

    /**
     * An action recovers, synchronous or asynchronous: SCHEDULE_RETRY runs its own action, whose stage, when it has
     * one, the test completes while the recovery waits, and its hop is the only one the call commits.
     */
    @Test
    void synchronousAndAsynchronousRecoveryActionsCommitTheirHop() throws Exception {
        bounded(() -> {
            Ticket syncTicket = new Ticket("sync");
            Outcome<Ticket, TicketState, TicketChange> sync =
                    machine(tickets(unavailable())).execute(syncTicket, TicketChange.PUBLISH);
            RegisteredStage<ActionOutcome> retried = registeredStage();
            StateMachine<Ticket, TicketState, TicketChange> asyncMachine = machine(tickets(unavailable(),
                    (TransitionBuilder<Ticket, TicketState, TicketChange> edge) -> edge.asyncAction(
                            RETRY_ACTION,
                            (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                                ctx.entity().calls.add(RETRY_ACTION.value());
                                return retried;
                            })));
            Ticket asyncTicket = new Ticket("async");
            CompletableFuture<Outcome<Ticket, TicketState, TicketChange>> call =
                    start(asyncMachine, asyncTicket);
            retried.awaitPendingRegistration();
            retried.complete(ActionOutcome.ok());
            Outcome<Ticket, TicketState, TicketChange> async = call.get(WAIT_SECONDS, TimeUnit.SECONDS);
            String expected = "FAILURE_ROUTED SCHEDULE_RETRY to RETRY_PENDING, kind Unavailable, no cause;"
                    + " ticket RETRY_PENDING after 1 write(s)";
            List<String> hop = List.of("READY -SCHEDULE_RETRY-> RETRY_PENDING ACTION schedule retry at depth 0");
            assertEquals(expected, routed(syncTicket, null, sync));
            assertEquals(hop, hops(sync));
            assertEquals(logged(PUBLISH_ACTION, RETRY_ACTION), syncTicket.calls);
            assertEquals(expected, routed(asyncTicket, null, async));
            assertEquals(hop, hops(async));
            assertEquals(logged(PUBLISH_ACTION, RETRY_ACTION), asyncTicket.calls);
        });
    }

    /**
     * A recovery entry runs none of its edge's guards: SCHEDULE_RETRY carries a guard that always rejects, and yet it
     * recovers PUBLISH without that guard running. Asked for directly, the same edge runs the guard, which rejects.
     */
    @Test
    void aRecoveryEntrySkipsTheGuardsThatAnOrdinaryEntryRuns() {
        bounded(() -> {
            List<Ticket> guarded = new ArrayList<>();
            StateMachine<Ticket, TicketState, TicketChange> machine = machine(tickets(
                    unavailable(),
                    (TransitionBuilder<Ticket, TicketState, TicketChange> edge) -> edge
                            .guard(new GuardName("retry budget"),
                                    (GuardContext<Ticket, TicketState, TicketChange> ctx) -> {
                                guarded.add(ctx.entity());
                                return GuardResult.reject(Reason.NO_RETRY_BUDGET_LEFT);
                            })
                            .action(RETRY_ACTION, recording(RETRY_ACTION))));
            Ticket recovering = new Ticket(1);
            assertEquals("FAILURE_ROUTED SCHEDULE_RETRY to RETRY_PENDING, kind Unavailable, no cause;"
                            + " ticket RETRY_PENDING after 1 write(s)",
                    routed(recovering, null, machine.execute(recovering, TicketChange.PUBLISH)));
            assertEquals(List.of(), guarded);
            Ticket asked = new Ticket(2);
            Outcome<Ticket, TicketState, TicketChange> ordinary = machine.execute(asked, TicketChange.SCHEDULE_RETRY);
            assertEquals(OutcomeCode.GUARD_REJECTED, ordinary.code());
            assertEquals(Optional.of("no retry budget left"), ordinary.explanation());
            assertEquals(List.of(asked), guarded);
            assertEquals(TicketState.READY, asked.state);
            assertEquals(0, asked.stateWrites);
        });
    }

    /**
     * An ordinary entry applies the edge's own rules, and a recovery entry does not chain. SCHEDULE_RETRY throws a
     * ProviderRejectedException, which its own rule routes to RECORD_REJECTION. Asked for directly, it takes that
     * route. Entered as PUBLISH's recovery, the same throw aborts the call with it as cause: neither its own rule, nor
     * its own fallback, nor PUBLISH's fallback runs, and nothing is written.
     */
    @Test
    void anOrdinaryEntryAppliesItsOwnRulesWhileARecoveryEntryDoesNotChain() {
        bounded(() -> {
            ProviderRejectedException refused = new ProviderRejectedException(RETRIES_REFUSED);
            StateMachine<Ticket, TicketState, TicketChange> machine = machine(tickets(
                    unavailable(),
                    (TransitionBuilder<Ticket, TicketState, TicketChange> edge) -> edge
                            .action(RETRY_ACTION,
                                    (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                                        ctx.entity().calls.add(RETRY_ACTION.value());
                                        throw refused;
                                    })
                            .recover(PublicationFailures.Rejected.class, TicketChange.RECORD_REJECTION,
                                    ProviderRejectedException.class)
                            .onFailure(TicketChange.MARK_INTEGRATION_FAILED)));
            Ticket asked = new Ticket(1);
            assertEquals("FAILURE_ROUTED RECORD_REJECTION to REJECTED_BY_PROVIDER, kind Rejected, the thrown exception;"
                            + " ticket REJECTED_BY_PROVIDER after 1 write(s)",
                    routed(asked, refused, machine.execute(asked, TicketChange.SCHEDULE_RETRY)));
            assertEquals(logged(RETRY_ACTION, REJECTION_ACTION), asked.calls);
            Ticket recovering = new Ticket(2);
            TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                    () -> machine.execute(recovering, TicketChange.PUBLISH));
            assertSame(refused, error.getCause());
            assertEquals(List.of(ActionEnd.failed(PUBLISH_ACTION), ActionEnd.threw(RETRY_ACTION)),
                    ActionEnd.of(error.journal()));
            assertEquals(logged(PUBLISH_ACTION, RETRY_ACTION), recovering.calls);
            assertEquals(TicketState.READY, recovering.state);
            assertEquals(0, recovering.stateWrites);
        });
    }

    /**
     * PUBLISH with the rules of the example graph and a synchronous action that logs "publish" and throws
     * {@code down}, which the rule of the kind Unavailable routes to SCHEDULE_RETRY.
     */
    private static UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>> throwsUnavailable(
            ServiceUnavailableException down) {
        return (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> RecoveryFixtures.exampleRules(
                publish.action(PUBLISH_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                    ctx.entity().calls.add(PUBLISH_ACTION.value());
                    throw down;
                }));
    }

    /** SCHEDULE_RETRY with a synchronous action that throws {@code failure}. */
    private static UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>> retryThrowing(
            RuntimeException failure) {
        return (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry.action(RETRY_ACTION,
                (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                    throw failure;
                });
    }

    /**
     * A recovery that throws loses neither failure. PUBLISH throws a ServiceUnavailableException, which its rule
     * routes to SCHEDULE_RETRY, whose action then throws, or completes its stage with, another exception: the call
     * aborts with that one as cause and holds, by identity, the one that selected the route as suppressed. A recovery
     * that rethrows the very exception that selected it leaves that exception the cause alone, and a route that a
     * returned failure selected has no exception to keep.
     */
    @Test
    void aRecoveryThatThrowsKeepsTheExceptionThatSelectedItAsSuppressed() {
        bounded(() -> {
            ServiceUnavailableException down = new ServiceUnavailableException(PROVIDER_DOWN);
            IllegalStateException broken = new IllegalStateException(SCHEDULER_DOWN);
            UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>> unavailableThrown =
                    throwsUnavailable(down);
            Map<ActionMode, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>> retries =
                    new EnumMap<>(ActionMode.class);
            retries.put(ActionMode.SYNC, retryThrowing(broken));
            retries.put(ActionMode.ASYNC, (TransitionBuilder<Ticket, TicketState, TicketChange> retry) ->
                    retry.asyncAction(RETRY_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) ->
                            CompletableFuture.failedFuture(broken)));
            for (Map.Entry<ActionMode, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>> retry
                    : retries.entrySet()) {
                String scenario = retry.getKey().name();
                Ticket ticket = new Ticket(scenario);
                StateMachine<Ticket, TicketState, TicketChange> machine =
                        machine(tickets(unavailableThrown, retry.getValue()));
                TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                        () -> machine.execute(ticket, TicketChange.PUBLISH), scenario);
                assertSame(broken, error.getCause(), scenario);
                assertEquals(1, error.getSuppressed().length, scenario);
                assertSame(down, error.getSuppressed()[0], scenario);
                assertEquals(TicketState.READY, ticket.state, scenario);
            }

            StateMachine<Ticket, TicketState, TicketChange> rethrowing =
                    machine(tickets(unavailableThrown, retryThrowing(down)));
            TransitionAbortedException same = assertThrows(TransitionAbortedException.class,
                    () -> rethrowing.execute(new Ticket("rethrown"), TicketChange.PUBLISH));
            assertSame(down, same.getCause());
            assertEquals(0, same.getSuppressed().length);

            StateMachine<Ticket, TicketState, TicketChange> returning =
                    machine(tickets(unavailable(), retryThrowing(broken)));
            TransitionAbortedException noException = assertThrows(TransitionAbortedException.class,
                    () -> returning.execute(new Ticket("returned"), TicketChange.PUBLISH));
            assertSame(broken, noException.getCause());
            assertEquals(0, noException.getSuppressed().length);
        });
    }

    /**
     * The engine's own abort of a recovery step loses no failure either. PUBLISH throws a ServiceUnavailableException,
     * which its rule routes to SCHEDULE_RETRY, whose action then returns null or a null stage, or whose stage
     * completes with null or outlasts the recovery edge's timeout: the call ends in the engine's abort of that step,
     * which holds, by identity, the exception that selected the route as suppressed. When the recovery action has
     * poisoned the unit of work first, through a cascade it caught, the call ends in that first poison, which the
     * engine leaves as it is.
     */
    @Test
    void anAbortOfARecoveryStepByTheEngineKeepsTheExceptionThatSelectedItAsSuppressed() {
        bounded(() -> {
            ServiceUnavailableException down = new ServiceUnavailableException(PROVIDER_DOWN);
            Map<EngineAbort, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>> retries =
                    new EnumMap<>(EngineAbort.class);
            retries.put(EngineAbort.NULL_OUTCOME,
                    (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry.action(RETRY_ACTION,
                            (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> null));
            retries.put(EngineAbort.NULL_STAGE,
                    (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry.asyncAction(
                            RETRY_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> null));
            retries.put(EngineAbort.STAGE_OF_NULL,
                    (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry.asyncAction(
                            RETRY_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) ->
                                    CompletableFuture.<ActionOutcome>completedFuture(null)));
            retries.put(EngineAbort.PENDING_STAGE,
                    (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry.asyncAction(
                            RETRY_ACTION,
                                    (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> pending())
                            .timeout(Duration.ofMillis(50)));
            for (Map.Entry<EngineAbort, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>> retry
                    : retries.entrySet()) {
                String scenario = retry.getKey().name();
                Ticket ticket = new Ticket(scenario);
                StateMachine<Ticket, TicketState, TicketChange> machine =
                        machine(tickets(throwsUnavailable(down), retry.getValue()));
                TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                        () -> machine.execute(ticket, TicketChange.PUBLISH), scenario);
                assertTrue(error.getMessage().contains(": " + retry.getKey().messageText), error.getMessage());
                assertEquals(1, error.getSuppressed().length, scenario);
                assertSame(down, error.getSuppressed()[0], scenario);
                assertEquals(TicketState.READY, ticket.state, scenario);
            }

            AtomicReference<TransitionAbortedException> caught = new AtomicReference<>();
            StateMachine<Ticket, TicketState, TicketChange> poisoning = machine(tickets(throwsUnavailable(down),
                    (TransitionBuilder<Ticket, TicketState, TicketChange> retry) -> retry.action(RETRY_ACTION,
                            (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                                try {
                                    ctx.cascade(RecoveryFixtures.KEY, new Ticket(PEER.id()), TicketChange.CLOSE);
                                } catch (TransitionAbortedException failure) {
                                    caught.set(failure);
                                }
                                return null;
                            })));
            TransitionAbortedException poison = assertThrows(TransitionAbortedException.class,
                    () -> poisoning.execute(new Ticket("poisoned"), TicketChange.PUBLISH));
            assertSame(caught.get(), poison);
            assertEquals(0, poison.getSuppressed().length);
        });
    }

    /** What a ticket logs when the hook of {@code change} runs. */
    private static String hookOf(TicketChange change) {
        return "hook of " + change;
    }

    /**
     * The recovery edge's own hook runs once the recovery has committed and sees the committed state, while the hook
     * of the failed PUBLISH never runs. PUBLISH is asynchronous, and its stage fails while the facade's call waits.
     */
    @Test
    void theRecoveryEdgesOwnHookRunsAfterTheCommit() throws Exception {
        bounded(() -> {
            RegisteredStage<ActionOutcome> stage = registeredStage();
            StateMachine<Ticket, TicketState, TicketChange> machine = machine(tickets(
                    (TransitionBuilder<Ticket, TicketState, TicketChange> publish) -> RecoveryFixtures.exampleRules(
                            publish.asyncAction(PUBLISH_ACTION,
                                    (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                                        ctx.entity().calls.add(PUBLISH_ACTION.value());
                                        return stage;
                                    }).afterCommit(new HookName("published"),
                                            (Ticket ticket) -> ticket.calls.add(hookOf(TicketChange.PUBLISH)))),
                    (TransitionBuilder<Ticket, TicketState, TicketChange> edge) -> edge
                            .action(RETRY_ACTION, recording(RETRY_ACTION))
                            .afterCommitWith(new HookName("retry scheduled"),
                                    (Ticket ticket, CommitContext<TicketState, TicketChange> commit) ->
                                            ticket.calls.add(hookOf(commit.transition()) + " sees " + ticket.state
                                                    + afterWrites(ticket.stateWrites)))));
            Ticket ticket = new Ticket(1);
            CompletableFuture<Outcome<Ticket, TicketState, TicketChange>> call =
                    start(machine, ticket);
            stage.awaitPendingRegistration();
            stage.completeExceptionally(new ServiceUnavailableException(PROVIDER_DOWN));
            assertEquals(OutcomeCode.FAILURE_ROUTED, call.get(WAIT_SECONDS, TimeUnit.SECONDS).code());
            assertEquals(List.of(PUBLISH_ACTION.value(), RETRY_ACTION.value(),
                    "hook of SCHEDULE_RETRY sees RETRY_PENDING after 1 write(s)"), ticket.calls);
        });
    }

    /**
     * SCHEDULE_RETRY with an action that fails in the three ways of a recovery: it returns a failure of the kind its
     * own rule lists, it throws {@code refused}, or its stage {@code unanswered} outlives its own timeout.
     */
    private static Map<RetryFault, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>>
            failingRetries(ProviderRejectedException refused, CompletableFuture<ActionOutcome> unanswered) {
        Map<RetryFault, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>> failures =
                new EnumMap<>(RetryFault.class);
        failures.put(RetryFault.RETURNED, (TransitionBuilder<Ticket, TicketState, TicketChange> edge) -> edge
                .action(RETRY_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                    ctx.entity().calls.add(RETRY_ACTION.value());
                    return ActionOutcome.failed(PublicationFailures.Rejected.class, RETRY_REFUSED);
                }));
        failures.put(RetryFault.THROWN, (TransitionBuilder<Ticket, TicketState, TicketChange> edge) -> edge
                .action(RETRY_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                    ctx.entity().calls.add(RETRY_ACTION.value());
                    throw refused;
                }));
        failures.put(RetryFault.TIMED_OUT, (TransitionBuilder<Ticket, TicketState, TicketChange> edge) -> edge
                .asyncAction(RETRY_ACTION, (TransitionContext<Ticket, TicketState, TicketChange> ctx) -> {
                    ctx.entity().calls.add(RETRY_ACTION.value());
                    return unanswered;
                })
                .timeout(Duration.ofMillis(100)));
        return failures;
    }

    /**
     * A recovery that fails ends the call as the current contract says, and no other route is tried. SCHEDULE_RETRY
     * recovers PUBLISH and fails in three ways: it returns a failure of the kind its own rule lists, it throws the
     * type its own rule lists, or its stage outlives its own timeout. Each aborts the call: with no cause, since the
     * failure PUBLISH returned had none; with the thrown exception; with a TimeoutException. Neither its own rule,
     * nor its own fallback, nor PUBLISH's fallback runs, the journal keeps both actions, and nothing is written, not
     * even once the pending stage completes late.
     */
    @Test
    void aRecoveryThatFailsAbortsTheCallAndTriesNoOtherRoute() {
        bounded(() -> {
            ProviderRejectedException refused = new ProviderRejectedException(RETRIES_REFUSED);
            CompletableFuture<ActionOutcome> unanswered = pending();
            Map<RetryFault, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>> failures =
                    failingRetries(refused, unanswered);
            List<String> ends = new ArrayList<>();
            List<Ticket> failedTickets = new ArrayList<>();
            try {
                for (Map.Entry<RetryFault, UnaryOperator<TransitionBuilder<Ticket, TicketState, TicketChange>>> failure
                        : failures.entrySet()) {
                    StateMachine<Ticket, TicketState, TicketChange> machine = machine(tickets(
                            unavailable(),
                            (TransitionBuilder<Ticket, TicketState, TicketChange> edge) ->
                                    failure.getValue().apply(edge)
                                            .recover(PublicationFailures.Rejected.class,
                                                    TicketChange.RECORD_REJECTION, ProviderRejectedException.class)
                                            .onFailure(TicketChange.MARK_INTEGRATION_FAILED)));
                    Ticket ticket = new Ticket(failure.getKey().label);
                    failedTickets.add(ticket);
                    TransitionAbortedException error = assertThrows(TransitionAbortedException.class,
                            () -> machine.execute(ticket, TicketChange.PUBLISH));
                    Throwable cause = error.getCause();
                    ends.add(failure.getKey().label + ": " + error.getClass().getSimpleName() + " with "
                            + (cause == null ? NO_CAUSE : cause == refused ? THE_THROWN
                                    : cause.getClass().getSimpleName())
                            + ", journal " + ActionEnd.of(error.journal()) + ", calls " + ticket.calls + "; "
                            + writtenTicket(ticket));
                }
            } finally {
                unanswered.complete(ActionOutcome.ok());
            }
            assertEquals(List.of(
                    "returns a failure: TransitionAbortedException with no cause,"
                            + " journal [publish FAILED, schedule retry FAILED], calls [publish, schedule retry];"
                            + " ticket READY after 0 write(s)",
                    "throws: TransitionAbortedException with the thrown exception,"
                            + " journal [publish FAILED, schedule retry THREW], calls [publish, schedule retry];"
                            + " ticket READY after 0 write(s)",
                    "times out: TransitionAbortedException with TimeoutException,"
                            + " journal [publish FAILED, schedule retry THREW], calls [publish, schedule retry];"
                            + " ticket READY after 0 write(s)"), ends);
            for (Ticket ticket : failedTickets) {
                assertEquals(TicketState.READY, ticket.state, ticket.id);
                assertEquals(0, ticket.stateWrites, ticket.id);
            }
        });
    }
}
