package io.github.graphmaquina.fray;

import static io.github.graphmaquina.fray.Ticket.ACTION;
import static io.github.graphmaquina.fray.Ticket.HOOK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.fray.Ticket.Move;
import io.github.graphmaquina.fray.Ticket.State;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.extension.ExtendWith;
import org.pastalab.fray.core.command.SystemTimeDelegateType;
import org.pastalab.fray.junit.junit5.FrayTestExtension;
import org.pastalab.fray.junit.junit5.annotations.FrayTest;

/** Calls on distinct tickets, which the library lets run at once, against the ways a wait or a submission can end. */
@ExtendWith(FrayTestExtension.class)
class AsyncCallFrayTest {

    private final CompletableFuture<ActionOutcome> stage = new CompletableFuture<>();
    private final Budget budget = new Budget();
    private final Threads threads = new Threads();
    private final Ticket ticket = new Ticket();
    private final Ticket other = new Ticket();

    @FrayTest(ignoreTimedBlock = false, systemTimeDelegateType = SystemTimeDelegateType.MOCK)
    void oneStageReleasesEveryCallThatWaitsForIt() {
        StateMachine<Ticket, State, Move> machine = Ticket.machine(this::waitForStage).asyncExecutor(threads).build();
        CompletableFuture<Outcome<Ticket, State, Move>> call = machine.async().execute(ticket, Move.FINISH);
        CompletableFuture<Outcome<Ticket, State, Move>> otherCall = machine.async().execute(other, Move.FINISH);
        stage.complete(ActionOutcome.ok());
        assertApplied(ticket, call.join());
        assertApplied(other, otherCall.join());
        budget.assertNotSpent();
    }

    /** "A call the executor has not started yet is skipped once the future is cancelled": docs/async-deadlines.md. */
    @FrayTest
    void aCallCancelledBeforeItStartsNeverRuns() throws InterruptedException {
        AtomicBoolean started = new AtomicBoolean();
        CompletableFuture<Outcome<Ticket, State, Move>> call = Ticket.machine(AsyncCallFrayTest::succeed)
                .asyncExecutor((Runnable task) -> threads.execute(() -> {
                    started.set(true);
                    task.run();
                })).build().async().execute(ticket, Move.FINISH);
        boolean skipped = call.cancel(true) && !started.get();
        threads.join();
        if (skipped) {
            assertEquals(State.OPEN, ticket.state());
        }
    }

    /** "Service finishes after wait timeout: no late graph-state commit": docs/async-deadlines.md. */
    @FrayTest(ignoreTimedBlock = false, systemTimeDelegateType = SystemTimeDelegateType.MOCK)
    void aTimeoutAndACompletionNeverBothWin() throws InterruptedException {
        StateMachine<Ticket, State, Move> machine = Ticket.machine((TransitionBuilder<Ticket, State, Move> edge) ->
                waitForStage(edge).timeout(Duration.ofMillis(1))).build();
        threads.execute(() -> finishOrAbort(machine));
        threads.execute(() -> stage.complete(ActionOutcome.ok()));
        threads.join();
    }

    @FrayTest
    void concurrentAbortsReportTheirOwnCall() throws InterruptedException {
        StateMachine<Ticket, State, Move> machine = aborting();
        threads.execute(() -> assertAborted(machine, ticket));
        threads.execute(() -> assertAborted(machine, other));
        threads.join();
    }

    /** Each iteration loads the library anew, so the first use of its classes falls inside the race. */
    @FrayTest
    void machinesBuiltAndUsedAtOnceDoNotDisturbEachOther() throws InterruptedException {
        threads.execute(() -> assertAborted(aborting(), ticket));
        threads.execute(() -> assertAborted(aborting(), other));
        threads.join();
    }

    /** A stage's own task, "queued on that pool", is taken by "another worker": docs/async-deadlines.md. */
    @FrayTest(ignoreTimedBlock = false, systemTimeDelegateType = SystemTimeDelegateType.MOCK)
    void aCallAndItsStageCanShareAPool() {
        ForkJoinPool pool = new ForkJoinPool(2);
        StateMachine<Ticket, State, Move> machine = Ticket.machine((TransitionBuilder<Ticket, State, Move> edge) ->
                edge.asyncAction(ACTION.value(), (TransitionContext<Ticket, State, Move> context) ->
                        CompletableFuture.supplyAsync(ActionOutcome::ok, pool))).asyncExecutor(pool).build();
        assertApplied(ticket, machine.async().execute(ticket, Move.FINISH).join());
        budget.assertNotSpent();
        pool.shutdown();
    }

    /** "A call that a hook starts on another thread, even one the hook waits for": docs/commit-and-persistence.md. */
    @FrayTest
    void aHookCanWaitForACallItStartsOnAnotherThread() {
        StateMachine<Ticket, State, Move> notified =
                Ticket.machine(AsyncCallFrayTest::succeed).asyncExecutor(threads).build();
        StateMachine<Ticket, State, Move> machine = Ticket.machine((TransitionBuilder<Ticket, State, Move> edge) ->
                succeed(edge).afterCommit(HOOK.value(), (Ticket committed) ->
                        assertApplied(other, notified.async().execute(other, Move.FINISH).join()))).build();
        assertApplied(ticket, machine.execute(ticket, Move.FINISH));
    }

    private TransitionBuilder<Ticket, State, Move> waitForStage(TransitionBuilder<Ticket, State, Move> edge) {
        return edge.asyncAction(ACTION.value(), (TransitionContext<Ticket, State, Move> context) -> stage);
    }

    private static StateMachine<Ticket, State, Move> aborting() {
        return Ticket.machine((TransitionBuilder<Ticket, State, Move> edge) ->
                edge.action(ACTION.value(), (TransitionContext<Ticket, State, Move> context) -> {
                    throw new IllegalStateException();
                })).build();
    }

    private static TransitionBuilder<Ticket, State, Move> succeed(TransitionBuilder<Ticket, State, Move> edge) {
        return edge.action(ACTION.value(), (TransitionContext<Ticket, State, Move> context) -> ActionOutcome.ok());
    }

    /** Either the call applies or its deadline ends it, and the ticket's state agrees. */
    private void finishOrAbort(StateMachine<Ticket, State, Move> machine) {
        try {
            assertApplied(ticket, machine.execute(ticket, Move.FINISH));
        } catch (TransitionAbortedException aborted) {
            assertInstanceOf(TimeoutException.class, aborted.getCause());
            assertEquals(State.OPEN, ticket.state());
        }
    }

    private static void assertApplied(Ticket ticket, Outcome<Ticket, State, Move> outcome) {
        assertInstanceOf(Outcome.Applied.class, outcome);
        assertSame(ticket, outcome.entity());
        assertEquals(State.DONE, ticket.state());
    }

    private static void assertAborted(StateMachine<Ticket, State, Move> machine, Ticket ticket) {
        TransitionAbortedException aborted = assertThrows(TransitionAbortedException.class,
                () -> machine.execute(ticket, Move.FINISH));
        assertSame(ticket, aborted.entity());
        assertSame(ticket, aborted.call().entity());
        assertEquals(State.OPEN, ticket.state());
    }
}
