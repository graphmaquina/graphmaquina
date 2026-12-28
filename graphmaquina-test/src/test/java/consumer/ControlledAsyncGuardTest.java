package consumer;

import static consumer.BoundedWaits.awaitBlocked;
import static consumer.BoundedWaits.awaitLatch;
import static io.github.graphmaquina.test.fixtures.CallbackNames.GATE_GUARD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.AsyncTransitionAction;
import io.github.graphmaquina.api.AsyncTransitionGuard;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.runtime.MachineRegistry;
import io.github.graphmaquina.runtime.StateMachines;
import io.github.graphmaquina.test.AsyncAssertions;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.fixtures.EntityId;
import io.github.graphmaquina.test.fixtures.TestDomain.Entity;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import io.github.graphmaquina.test.probe.ControlledAsyncAction;
import io.github.graphmaquina.test.probe.ControlledAsyncGuard;
import io.github.graphmaquina.test.probe.GuardCall;
import io.github.graphmaquina.test.probe.PendingInvocation;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * Contract of the controlled asynchronous guard fixture; {@link ControlledAsyncTest} holds the action's, except for
 * the budget check that exercises both fixtures and sits here because the parcel types are private to this class.
 * Nothing here sleeps: the test resumes when the engine has entered the guard, and the engine resumes when the test
 * answers that very invocation. A mismatch is read off the fields of the {@link GraphAssertionError}, not off its
 * type.
 */
class ControlledAsyncGuardTest {

    private static final MachineKey<Parcel, Status, Move> PARCEL =
            MachineKey.of(Parcel.class, Status.class, Move.class);
    private static final Duration BUDGET = Duration.ofMillis(50);
    private static final Duration GENEROUS = Duration.ofSeconds(2);

    // --- an asynchronous guard decides before the action is ever entered -------------------------------

    @Test
    void anAsyncGuardRejectionLeavesTheActionUnreached() {
        ControlledAsyncGuard<Parcel, Status, Move> gate = ControlledAsyncGuard.create();
        ControlledAsyncAction<Parcel, Status, Move> send = ControlledAsyncAction.create();
        CompletableFuture<Map.Entry<EntityId, Status>> seen = new CompletableFuture<>();
        gate.onCall(context -> seen.complete(Map.entry(context.entity().id(), context.to())));
        MachineRegistry registry = gatedRegistry(gate, send);
        try (registry; gate; send) {
            Parcel parcel = new Parcel(EntityId.GATED_PARCEL, Status.NEW);
            CompletableFuture<Outcome<Parcel, Status, Move>> result =
                    registry.of(PARCEL).async().execute(parcel, Move.SEND);
            PendingInvocation<GuardCall<Parcel, Status, Move>, GuardResult> call = gate.awaitInvocation(GENEROUS);
            assertEquals(Map.entry(EntityId.GATED_PARCEL, Status.SENT), seen.getNow(null));
            assertEquals(List.of(call), gate.invocations());
            assertSame(parcel, call.call().entity());
            assertEquals(Status.NEW, call.call().from());
            assertEquals(Status.SENT, call.call().to());
            assertTrue(call.complete(GuardResult.reject(Refusal.CLOSED_FOR_THE_DAY)));
            AsyncAssertions.await(result, GENEROUS).isRejected()
                    .isRejectedByGuardNamed(GATE_GUARD)
                    .hasReason(Refusal.CLOSED_FOR_THE_DAY)
                    .hasRecordedState(Status.NEW);
            assertEquals(List.of(), send.invocations());
            assertEquals(Status.NEW, parcel.status());
        }
    }

    @Test
    void guardInvocationsAreListedInEntryOrderAndTheListIsACopy() {
        ControlledAsyncGuard<Parcel, Status, Move> gate = ControlledAsyncGuard.create();
        ControlledAsyncAction<Parcel, Status, Move> send = ControlledAsyncAction.create();
        MachineRegistry registry = gatedRegistry(gate, send);
        try (registry; gate; send) {
            Parcel first = new Parcel(EntityId.FIRST, Status.NEW);
            CompletableFuture<Outcome<Parcel, Status, Move>> firstResult =
                    registry.of(PARCEL).async().execute(first, Move.SEND);
            PendingInvocation<GuardCall<Parcel, Status, Move>, GuardResult> call = gate.awaitInvocation(GENEROUS);
            List<PendingInvocation<GuardCall<Parcel, Status, Move>, GuardResult>> recorded = gate.invocations();
            assertEquals(List.of(call), recorded);
            assertTrue(call.complete(GuardResult.reject(Refusal.CLOSED_FOR_THE_DAY)));
            AsyncAssertions.await(firstResult, GENEROUS).isRejected().hasReason(Refusal.CLOSED_FOR_THE_DAY);

            Parcel later = new Parcel(EntityId.LATER, Status.NEW);
            CompletableFuture<Outcome<Parcel, Status, Move>> secondResult =
                    registry.of(PARCEL).async().execute(later, Move.SEND);
            PendingInvocation<GuardCall<Parcel, Status, Move>, GuardResult> laterCall =
                    gate.awaitInvocation(GENEROUS);
            assertTrue(laterCall.complete(GuardResult.reject(Refusal.STILL_CLOSED)));
            AsyncAssertions.await(secondResult, GENEROUS).isRejected().hasReason(Refusal.STILL_CLOSED);
            List<PendingInvocation<GuardCall<Parcel, Status, Move>, GuardResult>> history = gate.invocations();
            assertEquals(List.of(call, laterCall), history, BoundedWaits.FIRST_ENTERED_IS_LISTED_FIRST);
            assertSame(first, history.get(0).call().entity());
            assertSame(later, history.get(1).call().entity());
            assertEquals(List.of(call), recorded, BoundedWaits.HANDED_OUT_LIST_DOES_NOT_GROW);
        }
    }

    /**
     * As for the action fixture, a guard handle is delivered once its side effect has returned, so delivery can
     * overtake an invocation that entered earlier, while the history keeps the order in which they entered.
     */
    @Test
    void guardDeliveryFollowsPublicationAfterSuccessfulSideEffectsWhileHistoryKeepsEntryOrder() {
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        ControlledAsyncGuard<Parcel, Status, Move> gate = ControlledAsyncGuard.<Parcel, Status, Move>create()
                .onCall((GuardContext<Parcel, Status, Move> context) -> {
                    if (context.entity().id().equals(EntityId.FIRST)) {
                        firstEntered.countDown();
                        awaitLatch(releaseFirst, BoundedWaits.FIRST_NOT_RELEASED);
                    }
                });
        ControlledAsyncAction<Parcel, Status, Move> send = ControlledAsyncAction.create();
        MachineRegistry registry = gatedRegistry(gate, send);
        try (registry; gate; send) {
            Parcel first = new Parcel(EntityId.FIRST, Status.NEW);
            Parcel second = new Parcel(EntityId.SECOND, Status.NEW);
            CompletableFuture<Outcome<Parcel, Status, Move>> firstResult =
                    registry.of(PARCEL).async().execute(first, Move.SEND);
            try {
                awaitLatch(firstEntered, BoundedWaits.FIRST_NOT_ENTERED);
                CompletableFuture<Outcome<Parcel, Status, Move>> secondResult =
                        registry.of(PARCEL).async().execute(second, Move.SEND);
                PendingInvocation<GuardCall<Parcel, Status, Move>, GuardResult> secondCall =
                        gate.awaitInvocation(GENEROUS);

                assertSame(second, secondCall.call().entity());
                List<PendingInvocation<GuardCall<Parcel, Status, Move>, GuardResult>> history = gate.invocations();
                assertEquals(2, history.size());
                assertSame(first, history.get(0).call().entity());
                assertSame(second, history.get(1).call().entity());
                assertTrue(secondCall.complete(GuardResult.reject(Refusal.CLOSED_FOR_THE_DAY)));
                AsyncAssertions.await(secondResult, GENEROUS).isRejected().hasEntitySameAs(second);
            } finally {
                releaseFirst.countDown();
            }

            PendingInvocation<GuardCall<Parcel, Status, Move>, GuardResult> firstCall =
                    gate.awaitInvocation(GENEROUS);
            assertSame(first, firstCall.call().entity());
            assertTrue(firstCall.complete(GuardResult.reject(Refusal.CLOSED_FOR_THE_DAY)));
            AsyncAssertions.await(firstResult, GENEROUS).isRejected().hasEntitySameAs(first);
        }
    }

    @Test
    void closingTheGuardFixtureCancelsItsPendingInvocations() {
        ControlledAsyncGuard<Parcel, Status, Move> gate = ControlledAsyncGuard.create();
        ControlledAsyncAction<Parcel, Status, Move> send = ControlledAsyncAction.create();
        MachineRegistry registry = gatedRegistry(gate, send);
        try (registry; send) {
            Parcel parcel = new Parcel(EntityId.GATED_PARCEL, Status.NEW);
            CompletableFuture<Outcome<Parcel, Status, Move>> result =
                    registry.of(PARCEL).async().execute(parcel, Move.SEND);
            PendingInvocation<GuardCall<Parcel, Status, Move>, GuardResult> call = gate.awaitInvocation(GENEROUS);
            gate.close();
            gate.close();
            assertTrue(call.isCancelled());
            assertFalse(call.complete(GuardResult.pass()));
            AsyncAssertions.awaitFailure(result, GENEROUS).isAbort().hasCause(CancellationException.class);
            assertEquals(Status.NEW, parcel.status());
        }
    }

    @Test
    void aClosedGuardFixtureRefusesFurtherInvocations() {
        ControlledAsyncGuard<Parcel, Status, Move> gate = ControlledAsyncGuard.create();
        ControlledAsyncAction<Parcel, Status, Move> send = ControlledAsyncAction.create();
        gate.close();
        MachineRegistry registry = gatedRegistry(gate, send);
        try (registry; send) {
            Parcel parcel = new Parcel(EntityId.GATED_PARCEL, Status.NEW);
            CompletableFuture<Outcome<Parcel, Status, Move>> result =
                    registry.of(PARCEL).async().execute(parcel, Move.SEND);
            AsyncAssertions.awaitFailure(result, GENEROUS).isAbort().hasCause(IllegalStateException.class);
            assertEquals(List.of(), gate.invocations());
            assertEquals(Status.NEW, parcel.status());
        }
    }

    @Test
    void aClosedGuardFixtureHandsOutNoHandleAndFailsItsWaitAtOnce() {
        CountDownLatch entered = new CountDownLatch(1);
        ControlledAsyncGuard<Parcel, Status, Move> gate = ControlledAsyncGuard.<Parcel, Status, Move>create()
                .onCall((GuardContext<Parcel, Status, Move> context) -> entered.countDown());
        ControlledAsyncAction<Parcel, Status, Move> send = ControlledAsyncAction.create();
        MachineRegistry registry = gatedRegistry(gate, send);
        try (registry; gate; send) {
            Parcel parcel = new Parcel(EntityId.GATED_PARCEL, Status.NEW);
            CompletableFuture<Outcome<Parcel, Status, Move>> result =
                    registry.of(PARCEL).async().execute(parcel, Move.SEND);
            awaitLatch(entered, BoundedWaits.GUARD_NOT_ENTERED);
            gate.close();
            GraphAssertionError error =
                    assertThrows(GraphAssertionError.class, () -> gate.awaitInvocation(GENEROUS));
            assertEquals(Context.CONTROLLED_ASYNC_GUARD.text(), error.context().value());
            assertEquals(Property.INVOCATION.text(), error.property().label());
            assertEquals(Reported.OPEN_FIXTURE, error.expected());
            assertEquals(Reported.CLOSED, error.actual());
            AsyncAssertions.awaitFailure(result, GENEROUS).isAbort().hasCause(CancellationException.class);
        }
    }

    @Test
    void aGuardInvocationInItsSideEffectWhenTheFixtureClosesIsNotPublishedAfterwards() {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ControlledAsyncGuard<Parcel, Status, Move> gate = ControlledAsyncGuard.<Parcel, Status, Move>create()
                .onCall((GuardContext<Parcel, Status, Move> context) -> {
                    entered.countDown();
                    awaitLatch(release, BoundedWaits.SIDE_EFFECT_NOT_RELEASED);
                });
        ControlledAsyncAction<Parcel, Status, Move> send = ControlledAsyncAction.create();
        MachineRegistry registry = gatedRegistry(gate, send);
        try (registry; gate; send) {
            Parcel parcel = new Parcel(EntityId.GATED_PARCEL, Status.NEW);
            CompletableFuture<Outcome<Parcel, Status, Move>> result =
                    registry.of(PARCEL).async().execute(parcel, Move.SEND);
            awaitLatch(entered, BoundedWaits.GUARD_NOT_ENTERED);
            gate.close();
            release.countDown();
            AsyncAssertions.awaitFailure(result, GENEROUS).isAbort().hasCause(CancellationException.class);
            GraphAssertionError error =
                    assertThrows(GraphAssertionError.class, () -> gate.awaitInvocation(BUDGET));
            assertEquals(Reported.CLOSED, error.actual());
            assertEquals(1, gate.invocations().size());
            assertTrue(gate.invocations().get(0).isCancelled());
        }
    }

    @Test
    void closingTheGuardFixtureWakesAWaiterThatIsAlreadyBlocked() throws Exception {
        ControlledAsyncGuard<Parcel, Status, Move> gate = ControlledAsyncGuard.create();
        CompletableFuture<Throwable> ended = new CompletableFuture<>();
        Thread waiter = new Thread(() -> {
            try {
                gate.awaitInvocation(Duration.ofSeconds(30));
                ended.complete(null);
            } catch (RuntimeException | Error failure) {
                ended.complete(failure);
            }
        }, "guard-waiter");
        waiter.setDaemon(true);
        waiter.start();
        try {
            awaitBlocked(waiter);
            gate.close();
            GraphAssertionError error =
                    assertInstanceOf(GraphAssertionError.class, ended.get(2, TimeUnit.SECONDS));
            assertEquals(Context.CONTROLLED_ASYNC_GUARD.text(), error.context().value());
            assertEquals(Property.INVOCATION.text(), error.property().label());
            assertEquals(Reported.OPEN_FIXTURE, error.expected());
            assertEquals(Reported.CLOSED, error.actual());
        } finally {
            waiter.interrupt();
            waiter.join(2_000);
        }
    }

    @Test
    void aGuardSideEffectThatThrowsSettlesItsOwnInvocation() {
        IllegalStateException boom = new IllegalStateException("gate hook down");
        ControlledAsyncGuard<Parcel, Status, Move> gate = ControlledAsyncGuard.create();
        ControlledAsyncAction<Parcel, Status, Move> send = ControlledAsyncAction.create();
        gate.onCall(context -> {
            throw boom;
        });
        MachineRegistry registry = gatedRegistry(gate, send);
        try (registry; gate; send) {
            Parcel parcel = new Parcel(EntityId.GATED_PARCEL, Status.NEW);
            CompletableFuture<Outcome<Parcel, Status, Move>> result =
                    registry.of(PARCEL).async().execute(parcel, Move.SEND);
            AsyncAssertions.awaitFailure(result, GENEROUS).isAbort().hasCauseSameAs(boom);
            List<PendingInvocation<GuardCall<Parcel, Status, Move>, GuardResult>> recorded = gate.invocations();
            assertEquals(1, recorded.size());
            assertTrue(recorded.get(0).isDone());
            assertFalse(recorded.get(0).complete(GuardResult.pass()));
            assertEquals(List.of(), send.invocations());
        }
    }

    // --- a side effect that throws must not leave a stage nobody will answer ---------------------------

    @Test
    void aGuardSideEffectThatThrowsAnErrorSettlesItsOwnInvocation() {
        AssertionError boom = new AssertionError("gate assertion failed");
        ControlledAsyncGuard<Parcel, Status, Move> gate = ControlledAsyncGuard.create();
        ControlledAsyncAction<Parcel, Status, Move> send = ControlledAsyncAction.create();
        gate.onCall(context -> {
            throw boom;
        });
        MachineRegistry registry = gatedRegistry(gate, send);
        try (registry; gate; send) {
            Parcel parcel = new Parcel(EntityId.GATED_PARCEL, Status.NEW);
            CompletableFuture<Outcome<Parcel, Status, Move>> result =
                    registry.of(PARCEL).async().execute(parcel, Move.SEND);
            ExecutionException raised =
                    assertThrows(ExecutionException.class, () -> result.get(2, TimeUnit.SECONDS));
            assertSame(boom, raised.getCause());
            List<PendingInvocation<GuardCall<Parcel, Status, Move>, GuardResult>> recorded = gate.invocations();
            assertEquals(1, recorded.size());
            assertTrue(recorded.get(0).isDone(), BoundedWaits.STAGE_OF_THE_ERROR_IS_SETTLED);
            assertFalse(recorded.get(0).complete(GuardResult.pass()));
            GraphAssertionError error = assertThrows(GraphAssertionError.class,
                    () -> gate.awaitInvocation(BUDGET));
            assertEquals(Reported.NO_INVOCATION, error.actual());
            assertEquals(List.of(), send.invocations());
            assertEquals(Status.NEW, parcel.status());
        }
    }

    // --- the fixture's own wait is the test's budget, not the machine's --------------------------------

    @Test
    void theGuardFixtureFailsItsOwnWaitUnderItsOwnContext() {
        ControlledAsyncGuard<Parcel, Status, Move> gate = ControlledAsyncGuard.create();
        GraphAssertionError error =
                assertThrows(GraphAssertionError.class, () -> gate.awaitInvocation(BUDGET));
        assertEquals(Context.CONTROLLED_ASYNC_GUARD.text(), error.context().value());
        assertEquals(Property.INVOCATION.text(), error.property().label());
        assertEquals(Reported.within(BUDGET), error.expected());
        assertEquals(Reported.NO_INVOCATION, error.actual());
        gate.close();
    }

    @Test
    void anInterruptedGuardWaitKeepsTheInterruptFlag() {
        ControlledAsyncGuard<Parcel, Status, Move> gate = ControlledAsyncGuard.create();
        Thread.currentThread().interrupt();
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> gate.awaitInvocation(Duration.ofSeconds(30)));
        assertTrue(Thread.interrupted(), BoundedWaits.KEEPS_THE_INTERRUPT);
        assertEquals(Context.CONTROLLED_ASYNC_GUARD.text(), error.context().value());
        assertEquals(Reported.THREAD_INTERRUPTED, error.actual());
        gate.close();
    }

    @Test
    void aBudgetThatIsNotPositiveOrDoesNotFitInNanosecondsIsRejected() {
        ControlledAsyncAction<Entity, State, Id> action = ControlledAsyncAction.create();
        ControlledAsyncGuard<Parcel, Status, Move> gate = ControlledAsyncGuard.create();
        Duration tooLong = Duration.ofSeconds(Long.MAX_VALUE);
        assertThrows(NullPointerException.class, () -> action.awaitInvocation(null));
        assertThrows(NullPointerException.class, () -> gate.awaitInvocation(null));
        assertEquals(Reported.BUDGET_NOT_POSITIVE,
                assertThrows(IllegalArgumentException.class,
                        () -> action.awaitInvocation(Duration.ZERO)).getMessage());
        assertThrows(IllegalArgumentException.class, () -> action.awaitInvocation(Duration.ofMillis(-1)));
        assertThrows(IllegalArgumentException.class, () -> gate.awaitInvocation(Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> gate.awaitInvocation(Duration.ofSeconds(-1)));
        assertThrows(IllegalArgumentException.class, () -> action.awaitInvocation(tooLong));
        assertThrows(IllegalArgumentException.class, () -> gate.awaitInvocation(tooLong));
        action.close();
        gate.close();
    }

    private static MachineRegistry gatedRegistry(AsyncTransitionGuard<Parcel, Status, Move> guard,
                                                 AsyncTransitionAction<Parcel, Status, Move> action) {
        GraphDefinition<Parcel, Status, Move> graph = StateGraph.define(PARCEL)
                .initial(Status.NEW).terminal(Status.SENT)
                .statePolicy(Status.NEW, Refusal.ONLY_SENDING)
                .transition(Move.SEND, Status.NEW, Status.SENT)
                    .asyncAction(new ActionName("send"), action).asyncGuard(GATE_GUARD, guard).endTransition()
                .build();
        return MachineRegistry.builder()
                .add(StateMachines.from(graph).state(Parcel::status, Parcel::setStatus)
                        .identity(Parcel::id).asyncTimeout(Duration.ofSeconds(5)))
                .build();
    }

    /** States of the parcel machine: a parcel stays {@code NEW} until the gated send moves it to {@code SENT}. */
    private enum Status { NEW, SENT }

    /** Transition identifiers of the parcel machine. */
    private enum Move { SEND }

    /** The answers of the guard that refuses, and what {@link Status#NEW} says to an identifier it has no edge for. */
    @Getter
    @RequiredArgsConstructor
    private enum Refusal implements RejectionReason {

        CLOSED_FOR_THE_DAY("closed for the day"),
        STILL_CLOSED("still closed"),
        ONLY_SENDING("only sending");

        private final String text;
    }

    /** Entity of the parcel machine: an id and a mutable {@link Status}. */
    @Getter(AccessLevel.PACKAGE)
    @AllArgsConstructor(access = AccessLevel.PACKAGE)
    private static final class Parcel {

        private final EntityId id;
        private Status status;

        void setStatus(Status status) {
            this.status = status;
        }
    }
}
