package io.github.graphmaquina.fray;

import static io.github.graphmaquina.fray.Ticket.ACTION;
import static io.github.graphmaquina.fray.Ticket.GUARD;
import static io.github.graphmaquina.fray.Ticket.HOOK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.CallFailedException;
import io.github.graphmaquina.fray.Ticket.Move;
import io.github.graphmaquina.fray.Ticket.State;
import io.github.graphmaquina.runtime.MachineRegistry;
import io.github.graphmaquina.runtime.StateMachines;
import io.github.graphmaquina.test.RecordedTransition;
import io.github.graphmaquina.test.TransitionRecorder;
import io.github.graphmaquina.test.probe.ActionProbe;
import io.github.graphmaquina.test.probe.CallTrace;
import io.github.graphmaquina.test.probe.GuardProbe;
import io.github.graphmaquina.test.probe.HookProbe;
import io.github.graphmaquina.test.probe.StateWrite;
import io.github.graphmaquina.test.probe.StateWriteProbe;
import io.github.graphmaquina.test.probe.WriteStatus;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.extension.ExtendWith;
import org.pastalab.fray.junit.junit5.FrayTestExtension;
import org.pastalab.fray.junit.junit5.annotations.FrayTest;

/**
 * The recording fixtures called from two threads at once. Each script refuses one call by its number, so the ticket
 * recorded at that call's position must be the one that was refused, whichever thread got there first.
 */
@ExtendWith(FrayTestExtension.class)
class ProbesFrayTest {

    private static final RuntimeException REFUSAL = new IllegalStateException("scripted");

    private final CallTrace trace = CallTrace.create();
    private final Queue<Ticket> refused = new ConcurrentLinkedQueue<>();
    private final Threads threads = new Threads();

    @FrayTest
    void anActionProbeServesEachCallTheResponseOfItsPosition() throws InterruptedException {
        ActionProbe<Ticket, State, Move> probe =
                ActionProbe.<Ticket, State, Move>create(ACTION.value(), trace).thenReturn(ActionOutcome.ok())
                        .thenThrow(REFUSAL);
        finishTwo(Ticket.machine((TransitionBuilder<Ticket, State, Move> edge) -> edge.action(ACTION.value(), probe))
                .build());
        assertServedInOrder(probe.calls().snapshot(), probe.calls().snapshot().get(1).entity());
    }

    @FrayTest
    void aGuardProbeServesEachCallTheResponseOfItsPosition() throws InterruptedException {
        GuardProbe<Ticket, State, Move> probe =
                GuardProbe.<Ticket, State, Move>create(GUARD.value(), trace).thenReturn(GuardResult.pass())
                        .thenThrow(REFUSAL);
        finishTwo(Ticket.machine((TransitionBuilder<Ticket, State, Move> edge) ->
                succeed(edge).guard(GUARD.value(), probe)).build());
        assertServedInOrder(probe.calls().snapshot(), probe.calls().snapshot().get(1).entity());
    }

    @FrayTest
    void aHookProbeServesEachCallTheResponseOfItsPosition() throws InterruptedException {
        HookProbe<Ticket> probe = HookProbe.<Ticket>create(HOOK.value(), trace).thenSucceed().thenThrow(REFUSAL);
        finishTwo(Ticket.machine((TransitionBuilder<Ticket, State, Move> edge) ->
                succeed(edge).afterCommit(HOOK.value(), probe)).build());
        assertServedInOrder(probe.calls().snapshot(), probe.calls().snapshot().get(1));
    }

    /** "The list is complete and in entry order at every instant": StateWriteProbe. */
    @FrayTest
    void aStateWriteProbeListsEveryWriteInEntryOrderAtAnyInstant() throws InterruptedException {
        AtomicReference<StateWriteProbe<Ticket, State>> self = new AtomicReference<>();
        AtomicReference<List<StateWrite<Ticket, State>>> duringTheSecond = new AtomicReference<>();
        StateWriteProbe<Ticket, State> probe = StateWriteProbe.<Ticket, State>wrapping((Ticket ticket, State state) -> {
            duringTheSecond.set(self.get().writes());
            ticket.setState(state);
        }).failOnCall(1, REFUSAL);
        self.set(probe);
        finishTwo(StateMachines.from(Ticket.graph(ProbesFrayTest::succeed)).state(Ticket::state, probe).build());
        List<StateWrite<Ticket, State>> writes = probe.writes();
        assertEquals(List.of(WriteStatus.THREW, WriteStatus.RETURNED),
                writes.stream().map((StateWrite<Ticket, State> write) -> write.status()).toList());
        assertEquals(List.of(writes.get(0).entity()), List.copyOf(refused));
        assertSame(writes.get(0).entity(), duringTheSecond.get().get(0).entity());
    }

    @FrayTest
    void aRecorderNumbersEachCompletedCallByItsPosition() throws InterruptedException {
        TransitionRecorder recorder = TransitionRecorder.create();
        finishTwo(MachineRegistry.builder().add(Ticket.machine(ProbesFrayTest::succeed)
                .identity(System::identityHashCode)).observer(recorder).build()
                .of(Ticket.KEY));
        List<RecordedTransition> recorded = recorder.snapshot();
        assertEquals(List.of(0L, 1L), recorded.stream().map(RecordedTransition::sequence).toList());
    }

    private static TransitionBuilder<Ticket, State, Move> succeed(TransitionBuilder<Ticket, State, Move> edge) {
        return edge.action(ACTION.value(), (TransitionContext<Ticket, State, Move> context) -> ActionOutcome.ok());
    }

    /** Finishes two tickets on two threads, and keeps in {@link #refused} each one whose call failed. */
    private void finishTwo(StateMachine<Ticket, State, Move> machine) throws InterruptedException {
        for (Ticket ticket : List.of(new Ticket(), new Ticket())) {
            threads.execute(() -> {
                try {
                    machine.execute(ticket, Move.FINISH);
                } catch (CallFailedException failure) {
                    refused.add(ticket);
                }
            });
        }
        threads.join();
    }

    private void assertServedInOrder(List<?> calls, Ticket second) {
        assertEquals(List.of(second), List.copyOf(refused));
        assertEquals(2, trace.events().size());
        for (int position = 0; position < 2; position++) {
            assertEquals(position, trace.events().get(position).sequence());
            assertSame(calls.get(position), trace.events().get(position).call());
        }
    }
}
