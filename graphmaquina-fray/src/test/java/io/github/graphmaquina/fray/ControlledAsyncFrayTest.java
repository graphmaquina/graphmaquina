package io.github.graphmaquina.fray;

import static io.github.graphmaquina.fray.Ticket.ACTION;
import static io.github.graphmaquina.fray.Ticket.GUARD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.fray.Ticket.Move;
import io.github.graphmaquina.fray.Ticket.State;
import io.github.graphmaquina.test.AsyncAssertions;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.probe.ActionCall;
import io.github.graphmaquina.test.probe.ControlledAsyncAction;
import io.github.graphmaquina.test.probe.ControlledAsyncGuard;
import io.github.graphmaquina.test.probe.PendingInvocation;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.extension.ExtendWith;
import org.pastalab.fray.core.command.SystemTimeDelegateType;
import org.pastalab.fray.junit.junit5.FrayTestExtension;
import org.pastalab.fray.junit.junit5.annotations.FrayTest;

/** The controlled asynchronous fixtures while calls enter them, tests answer them and their owner closes them. */
@ExtendWith(FrayTestExtension.class)
class ControlledAsyncFrayTest {

    private final ControlledAsyncAction<Ticket, State, Move> action = ControlledAsyncAction.create();
    private final ControlledAsyncGuard<Ticket, State, Move> guard = ControlledAsyncGuard.create();
    private final Budget budget = new Budget();
    private final Threads threads = new Threads();
    private final Ticket ticket = new Ticket();

    /** "Each arrives with its own handle and is answered on its own": docs/testing-samples.md. */
    @FrayTest(ignoreTimedBlock = false, systemTimeDelegateType = SystemTimeDelegateType.MOCK)
    void concurrentInvocationsAreAnsweredOnTheirOwn() {
        StateMachine<Ticket, State, Move> machine = Ticket.machine((TransitionBuilder<Ticket, State, Move> edge) ->
                edge.asyncGuard(GUARD.value(), guard).asyncAction(ACTION.value(), action))
                .asyncExecutor(threads).build();
        Ticket other = new Ticket();
        CompletableFuture<Outcome<Ticket, State, Move>> call = machine.async().execute(ticket, Move.FINISH);
        CompletableFuture<Outcome<Ticket, State, Move>> otherCall = machine.async().execute(other, Move.FINISH);
        guard.awaitInvocation(Budget.DAY).complete(GuardResult.pass());
        guard.awaitInvocation(Budget.DAY).complete(GuardResult.pass());
        for (int answered = 0; answered < 2; answered++) {
            PendingInvocation<ActionCall<Ticket, State, Move>, ActionOutcome> pending =
                    action.awaitInvocation(Budget.DAY);
            if (pending.call().entity() == ticket) {
                pending.complete(ActionOutcome.ok());
            } else {
                pending.fail(new IllegalStateException());
            }
        }
        AsyncAssertions.await(call, Budget.DAY).isApplied().hasEntitySameAs(ticket);
        AsyncAssertions.awaitFailure(otherCall, Budget.DAY);
        assertEquals(State.OPEN, other.state());
        budget.assertNotSpent();
    }

    /** A second answer, "or one that arrives after the fixture was closed, returns false": PendingInvocation. */
    @FrayTest
    void anAnswerCountsOnlyIfItCameBeforeTheClose() throws InterruptedException {
        controlledAction().async().execute(ticket, Move.FINISH);
        PendingInvocation<ActionCall<Ticket, State, Move>, ActionOutcome> pending = action.awaitInvocation(Budget.DAY);
        AtomicBoolean counted = new AtomicBoolean();
        Threads owners = new Threads();
        owners.execute(() -> counted.set(pending.complete(ActionOutcome.ok())));
        owners.execute(action::close);
        owners.join();
        threads.join();
        assertEquals(counted.get() ? State.DONE : State.OPEN, ticket.state());
    }

    /** Closing releases "a worker blocked inside the action" and "refuses further invocations". */
    @FrayTest
    void closingTheActionReleasesOrRefusesTheCall() throws InterruptedException {
        StateMachine<Ticket, State, Move> machine = controlledAction();
        threads.execute(() -> {
            try {
                machine.execute(ticket, Move.FINISH);
            } catch (GraphAssertionError refused) {
                assertEquals("closed", refused.actual());
            } catch (TransitionAbortedException released) {
                assertInstanceOf(CancellationException.class, released.getCause());
            }
        });
        threads.execute(action::close);
        threads.join();
        assertEquals(State.OPEN, ticket.state());
    }

    @FrayTest
    void closingTheGuardReleasesOrRefusesTheCall() throws InterruptedException {
        StateMachine<Ticket, State, Move> machine = Ticket.machine((TransitionBuilder<Ticket, State, Move> edge) ->
                edge.asyncGuard(GUARD.value(), guard).action(ACTION.value(),
                        (TransitionContext<Ticket, State, Move> context) -> ActionOutcome.ok())).build();
        threads.execute(() -> {
            Throwable cause = assertThrows(TransitionAbortedException.class,
                    () -> machine.execute(ticket, Move.FINISH)).getCause();
            assertFalse(cause instanceof TimeoutException, "neither released nor refused");
        });
        threads.execute(guard::close);
        threads.join();
        assertEquals(State.OPEN, ticket.state());
    }

    /** "A wait that is already blocked when the fixture closes is woken by the close": ControlledAsyncAction. */
    @FrayTest(ignoreTimedBlock = false, systemTimeDelegateType = SystemTimeDelegateType.MOCK)
    void closingWakesABlockedWait() throws InterruptedException {
        threads.execute(() -> assertClosed(() -> action.awaitInvocation(Budget.DAY)));
        threads.execute(() -> assertClosed(() -> guard.awaitInvocation(Budget.DAY)));
        action.close();
        guard.close();
        threads.join();
        budget.assertNotSpent();
    }

    private StateMachine<Ticket, State, Move> controlledAction() {
        return Ticket.machine((TransitionBuilder<Ticket, State, Move> edge) -> edge.asyncAction(ACTION.value(), action))
                .asyncExecutor(threads).build();
    }

    private static void assertClosed(Runnable wait) {
        assertEquals("closed", assertThrows(GraphAssertionError.class, wait::run).actual());
    }
}
