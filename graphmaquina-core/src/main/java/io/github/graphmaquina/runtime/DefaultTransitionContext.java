package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.CascadePolicy;
import io.github.graphmaquina.api.FlowContext;
import io.github.graphmaquina.api.Machine;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.PeerView;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.error.StaleContextException;
import io.github.graphmaquina.internal.Messages;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * Live {@link TransitionContext} handed to an action: entity, edge, depth, peers, cascading and the call's flow. Each
 * cascade first passes {@link #checkCascade}, which also says how it holds the guard count of its call.
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class DefaultTransitionContext<E, S extends Enum<S>, T extends Enum<T>>
        implements TransitionContext<E, S, T>, ContextHandle {

    /**
     * The transaction of the call while this context is live; once it is invalidated, its machine's released one,
     * which keeps nothing of the call reachable. Not final, so {@code @NonNull} puts it in the constructor.
     */
    @NonNull
    private Transaction tx;
    private final DefaultStateMachine<E, S, T> machine;
    @Getter
    private final E entity;
    private final TransitionSpec<E, S, T> spec;
    @Getter
    private final int depth;
    private final Optional<Object> operationInput;
    private final Thread owner = Thread.currentThread();
    private boolean stale;

    @Override public S from() { return spec.from(); }

    @Override public T transition() { return spec.transition(); }

    @Override public S to() { return spec.to(); }

    @Override
    public Optional<?> input() {
        return operationInput;
    }

    @Override
    public <P, Q extends Enum<Q>, U extends Enum<U>> PeerView<P, Q, U> peer(@NonNull MachineKey<P, Q, U> key) {
        check();
        return Cascades.peer(tx, this, this::checkedUnit, key);
    }

    @Override
    public <P, Q extends Enum<Q>, U extends Enum<U>> Outcome<P, Q, U> cascade(@NonNull MachineKey<P, Q, U> key,
                                                                              @NonNull P peer, @NonNull U transition) {
        checkCascade();
        UnitOfWork uow = tx.uow();
        int guards = uow.guards;
        uow.guards = 0;
        try {
            return Cascades.cascade(tx, this, key, peer, transition);
        } finally {
            uow.guards = guards;
        }
    }

    @Override
    public <P, Q extends Enum<Q>, U extends Enum<U>> List<Outcome<P, Q, U>> cascadeAll(
            @NonNull MachineKey<P, Q, U> key, @NonNull Collection<? extends P> peers, @NonNull U transition,
            @NonNull CascadePolicy policy) {
        checkCascade();
        UnitOfWork uow = tx.uow();
        int guards = uow.guards;
        uow.guards = 0;
        try {
            return Cascades.cascadeAll(tx, this, key, peers, transition, policy);
        } finally {
            uow.guards = guards;
        }
    }

    /**
     * Checks this context and then the poison before it resolves the facade, as the cascades by facade do. A read
     * stages nothing: an unknown facade throws here without poisoning the transaction.
     */
    @Override
    public <P, Q extends Enum<Q>, U extends Enum<U>, M extends Machine<P, Q, U>> PeerView<P, Q, U> peer(
            @NonNull Class<M> peer) {
        check();
        return Cascades.peer(tx, this, this::checkedUnit, Cascades.peerKeyFor(tx, this, peer));
    }

    /** An unknown facade poisons the transaction, as an unknown key does once the cascade looks its machine up. */
    @Override
    public <P, Q extends Enum<Q>, U extends Enum<U>, M extends Machine<P, Q, U>> Outcome<P, Q, U> cascade(
            @NonNull Class<M> peer, @NonNull P entity, @NonNull U transition) {
        checkCascade();
        UnitOfWork uow = tx.uow();
        int guards = uow.guards;
        uow.guards = 0;
        try {
            return Cascades.cascade(tx, this, tx.cascadeKeyFor(this, peer), entity, transition);
        } finally {
            uow.guards = guards;
        }
    }

    /**
     * An unknown facade poisons the transaction, as an unknown key does: either is refused whatever valid elements
     * the collection holds, and an empty collection too. A null element is refused first, without poisoning, as it
     * is for a key.
     */
    @Override
    public <P, Q extends Enum<Q>, U extends Enum<U>, M extends Machine<P, Q, U>> List<Outcome<P, Q, U>> cascadeAll(
            @NonNull Class<M> peer, @NonNull Collection<? extends P> peers, @NonNull U transition,
            @NonNull CascadePolicy policy) {
        checkCascade();
        UnitOfWork uow = tx.uow();
        int guards = uow.guards;
        uow.guards = 0;
        try {
            return Cascades.cascadeAll(tx, this, peer, peers, transition, policy);
        } finally {
            uow.guards = guards;
        }
    }

    /**
     * Checks this context, then hands out a writable handle on the call's flow that runs the same check first. It
     * does not create the flow: the handle's first write does, unless the call records its trail, whose flow exists
     * from its start.
     */
    @Override
    public FlowContext flow() {
        check();
        return tx.flow(this::checkedUnit, depth);
    }

    /** Checks this context, then answers the instant of the request, as {@link RequestScope} reads it. */
    @Override
    public Instant now() {
        check();
        return tx.uow().request().now();
    }

    /** Only from the thread running process(), and only while the transaction is alive. */
    void check() {
        if (stale) {
            throw new StaleContextException(machine.key(), entity);
        }
        if (Thread.currentThread() != owner) {
            throw new WrongThreadException(Messages.CONTEXT_PREFIX + machine.key()
                    + Messages.WRONG_THREAD_TEXT + "process(): " + owner.getName());
        }
    }

    /**
     * Checks this context, then refuses a cascade made inside the scope of a check that a guard started, where the
     * thread's innermost scope is that check's and not this context's call, as {@link Reentrancy#requireInnermost}
     * says, before the cascade checks anything else, so before it can poison the transaction or stage a hop. A cascade
     * that passes then runs with the guard count of its call's unit of work held at 0, restored by a store as the first
     * statement of a finally: what it runs, its steps' identity functions, state getters, binding lookups and actions,
     * the text of a failure it records, runs as no guard does, so it cannot start a check even when a guard made the
     * cascade through a kept context, and the guards of its steps count from 0.
     */
    private void checkCascade() {
        check();
        Reentrancy.requireInnermost(tx.uow(), machine.key(), entity);
    }

    /** The call's unit of work, once this context is checked: what its peer views and its flow read and write. */
    UnitOfWork checkedUnit() {
        check();
        return tx.uow();
    }

    @Override public MachineKey<?, ?, ?> machineKey() { return machine.key(); }

    @Override public Object entityInstance() { return entity; }

    @Override public Enum<?> fromState() { return spec.from(); }

    @Override public Enum<?> requestedTransition() { return spec.transition(); }

    @Override public Enum<?> toState() { return spec.to(); }

    @Override public int contextDepth() { return depth; }

    /** Ends the lifetime of this context, which lets go of the call's transaction and so of its unit of work. */
    @Override
    public void invalidate() {
        stale = true;
        tx = machine.releasedTransaction();
    }
}
