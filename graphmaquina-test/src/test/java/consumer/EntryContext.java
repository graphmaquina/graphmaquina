package consumer;

import io.github.graphmaquina.api.CascadePolicy;
import io.github.graphmaquina.api.FlowContext;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.Machine;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.MemoKey;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.PeerView;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.test.fixtures.TestDomain.Entity;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import lombok.NonNull;

/**
 * The context of a root call that takes {@code entity} from NEW to READY through PREPARE, for a guard or an action
 * called without a machine. It answers what a probe reads on entry and refuses everything else.
 */
record EntryContext(@NonNull Entity entity)
        implements GuardContext<Entity, State, Id>, TransitionContext<Entity, State, Id> {

    @Override
    public State from() { return State.NEW; }

    @Override
    public Id transition() { return Id.PREPARE; }

    @Override
    public State to() { return State.READY; }

    @Override
    public int depth() { return 0; }

    @Override
    public Optional<?> input() { return Optional.empty(); }

    @Override
    public <I> Optional<I> input(Class<I> type) { return Optional.empty(); }

    @Override
    public <I> Optional<I> inputIfInstance(Class<I> type) { throw notReadOnEntry(); }

    @Override
    public <P, Q extends Enum<Q>, U extends Enum<U>> PeerView<P, Q, U> peer(MachineKey<P, Q, U> key) {
        throw notReadOnEntry();
    }

    @Override
    public <P, Q extends Enum<Q>, U extends Enum<U>, M extends Machine<P, Q, U>> PeerView<P, Q, U> peer(
            Class<M> peer) {
        throw notReadOnEntry();
    }

    @Override
    public <P, Q extends Enum<Q>, U extends Enum<U>> Outcome<P, Q, U> cascade(
            MachineKey<P, Q, U> key, P peer, U transition) {
        throw notReadOnEntry();
    }

    @Override
    public <P, Q extends Enum<Q>, U extends Enum<U>, M extends Machine<P, Q, U>> Outcome<P, Q, U> cascade(
            Class<M> peer, P entity, U transition) {
        throw notReadOnEntry();
    }

    @Override
    public <P, Q extends Enum<Q>, U extends Enum<U>> List<Outcome<P, Q, U>> cascadeAll(
            MachineKey<P, Q, U> key, Collection<? extends P> peers, U transition, CascadePolicy policy) {
        throw notReadOnEntry();
    }

    @Override
    public <P, Q extends Enum<Q>, U extends Enum<U>, M extends Machine<P, Q, U>> List<Outcome<P, Q, U>> cascadeAll(
            Class<M> peer, Collection<? extends P> peers, U transition, CascadePolicy policy) {
        throw notReadOnEntry();
    }

    @Override
    public FlowContext flow() { throw notReadOnEntry(); }

    @Override
    public Instant now() { throw notReadOnEntry(); }

    @Override
    public <V> V memo(MemoKey<V> key, Supplier<? extends V> supplier) { throw notReadOnEntry(); }

    private static UnsupportedOperationException notReadOnEntry() {
        return new UnsupportedOperationException("a probe does not read this on entry");
    }
}
