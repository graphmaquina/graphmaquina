package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.CallFailure;
import io.github.graphmaquina.api.CallOrigin;
import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.CallRequest;
import io.github.graphmaquina.api.FlowEntry;
import io.github.graphmaquina.api.IgnoreReason;
import io.github.graphmaquina.api.MachineCall;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.PeerView;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.api.WatchRule;
import io.github.graphmaquina.api.WatchSpec;
import io.github.graphmaquina.error.AbortDetails;
import io.github.graphmaquina.error.CallFailedException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.error.WatchChainExceededException;
import io.github.graphmaquina.internal.CallFailureFlows;
import io.github.graphmaquina.internal.FrozenFlow;
import io.github.graphmaquina.internal.Interrupts;
import io.github.graphmaquina.internal.StateMember;
import io.github.graphmaquina.internal.Subject;
import io.github.graphmaquina.internal.Texts;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A reevaluation of an entity of a machine: under the reentrancy marker, the state read and the watch of that state,
 * which selects the edge that then runs as a root call, or none. Its state read, and the end of a call that failed
 * before it ran an edge, serve an advance too, as {@link Attempts} runs it.
 */
final class Reevaluation {

    private Reevaluation() { }

    /**
     * The watch level of {@code levels} counts reaction -> transition -> reaction, so a level above 0 is a watch
     * reaction; the automatic level passes on to the commit of the selected edge, whose chains start above it.
     * Exceeding maxWatchChain throws WatchChainExceededException after the reentrancy check and the state read, before
     * any watch function runs. The state read and the watch functions, peersOf and the conditions, run with the
     * reentrancy marker set, so none of them can start a transition on this thread: a nested root would begin a chain
     * of its own that maxWatchChain never counts. The marker is released before the selected edge runs as a root.
     * Observers see the whole of it as one call, which ends in RESOLVE if it throws before an edge runs, and so does
     * its log. Such a failure has no transaction. When {@code machine} records its trail, the failure carries a flow
     * of its own, attached before the observers hear of it: the entity, no value, and at most one Failed entry, read
     * then, as OutcomeFlows.endWith says. When the clock throws anything but an Error or answers null, the entry is
     * omitted; a distinct clock failure is suppressed on the call's failure. Without a trail it carries the empty
     * flow, and an Error carries none. An Error the clock throws while it reads that entry's instant propagates in
     * place of the failure, and the observers hear of that Error. The log's start line names {@code trigger}: the id of
     * the call whose commit triggered this watch reaction, when that call logged, and empty for a reevaluation the
     * application made.
     */
    static <E, S extends Enum<S>, T extends Enum<T>> Outcome<E, S, T> reevaluate(DefaultStateMachine<E, S, T> machine,
                                                                               E entity, ChainLevels levels,
                                                                               Optional<Long> trigger) {
        Reentrancy.check(machine.key(), entity);
        CallOrigin origin = levels.watch() > 0 ? CallOrigin.WATCH_REACTION : CallOrigin.APPLICATION;
        CallLog log = CallLog.open(trigger);
        Optional<Observed> observed = RootCall.observe(machine, entity, CallRequest.REEVALUATE,
                Optional.empty(), origin, log);
        S state;
        Optional<WatchSpec<E, S, T, ?, ?, ?>> watch;
        Optional<T> selected = Optional.empty();
        try {
            if (log.debug()) {
                log.start(machine.key(), Texts.describe(CallRequest.REEVALUATE));
            }
            Reentrancy.Cell cell = Reentrancy.enter(machine.key(), entity);
            try {
                state = stateOf(machine, entity, observed, CallRequest.REEVALUATE, origin);
                requireChain(machine, entity, observed, origin, state, levels.watch());
                watch = machine.definition().watch(state);
                if (watch.isPresent()) {
                    selected = selection(machine, watch.get(), entity, observed, origin, state);
                }
            } finally {
                cell.active = false;
            }
        } catch (Throwable thrown) {
            unresolvedEnd(machine, entity, observed, log, thrown);
            throw thrown;
        }
        if (watch.isEmpty()) {
            return RootCall.ignored(observed, log, new Outcome.Ignored<>(entity, state, IgnoreReason.NO_WATCH));
        }
        if (selected.isEmpty()) {
            return RootCall.ignored(observed, log, new Outcome.Ignored<>(entity, state, IgnoreReason.NO_RULE_MATCHED));
        }
        T resolved = selected.orElseThrow();
        return RootCall.run(machine, entity, CallRequest.REEVALUATE, Optional.empty(), origin, observed, log,
                (Transaction tx) -> tx.transition(machine, entity, resolved, 0), levels, Optional.empty()).outcome();
    }

    /**
     * The state a reevaluation or an advance, as {@code request} says, reads before it runs an edge; a getter that
     * throws or answers null aborts the call as {@link #unresolved} says.
     */
    static <E, S extends Enum<S>, T extends Enum<T>> S stateOf(DefaultStateMachine<E, S, T> machine, E entity,
                                                               Optional<Observed> observed, CallRequest request,
                                                               CallOrigin origin) {
        try {
            return machine.readState(entity);
        } catch (Error fatal) {
            throw fatal;
        } catch (Throwable e) {
            Interrupts.keep(e);
            throw unresolved(machine, entity, observed, request, origin, Optional.empty(),
                    Subject.Work.READING_ENTITY, e);
        }
    }

    /** Refuses a watch reaction past maxWatchChain once the state is read, before any watch function runs. */
    private static <E, S extends Enum<S>, T extends Enum<T>> void requireChain(
            DefaultStateMachine<E, S, T> machine, E entity, Optional<Observed> observed, CallOrigin origin, S state,
            int chain) {
        if (chain > machine.registry().maxWatchChain()) {
            AbortDetails details = new AbortDetails(machine.key(), entity, Optional.of(state), Optional.empty(),
                    Optional.empty(), Optional.empty(), List.of(), List.of());
            MachineCall call = RootCall.callOf(machine, entity, observed, CallRequest.REEVALUATE, origin);
            throw new WatchChainExceededException(call, details, machine.registry().maxWatchChain());
        }
    }

    /**
     * The identifier that {@code watch}, the watch of {@code state}, selects, as {@link #firstMatch} says; a watch
     * function that throws aborts the reevaluation as {@link #unresolved} says.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> Optional<T> selection(
            DefaultStateMachine<E, S, T> machine, WatchSpec<E, S, T, ?, ?, ?> watch, E entity,
            Optional<Observed> observed, CallOrigin origin, S state) {
        try {
            return firstMatch(machine, watch, entity);
        } catch (Error fatal) {
            throw fatal;
        } catch (Throwable e) {
            Interrupts.keep(e);
            throw unresolved(machine, entity, observed, CallRequest.REEVALUATE, origin, Optional.of(state),
                    Subject.Work.WATCHING, e);
        }
    }

    /**
     * Ends a reevaluation, or an advance, that {@code thrown} ended before an edge ran, in RESOLVE with nothing
     * written: attaches its own flow to a failure of the call when the machine records its trail, logs its failed
     * line, unless it is an Error, and tells the observers. An Error that the trail's clock or the failed line throws
     * is thrown in its place, once the observers heard of it.
     */
    static <E, S extends Enum<S>, T extends Enum<T>> void unresolvedEnd(
            DefaultStateMachine<E, S, T> machine, E entity, Optional<Observed> observed, CallLog log,
            Throwable thrown) {
        if (machine.trail().isPresent() && thrown instanceof CallFailedException own) {
            List<FlowEntry> entries = new ArrayList<>(1);
            try {
                OutcomeFlows.endWith(entries, new CallFailure(CallPhase.RESOLVE, StatesWritten.NONE, own),
                        machine.trail().get());
            } catch (Error fatal) {
                RootCall.failed(observed, CallPhase.RESOLVE, StatesWritten.NONE, fatal);
                throw fatal;
            }
            CallFailureFlows.attach(own, new FrozenFlow(Optional.of(entity), Map.of(), entries));
        }
        if (log.debug() && !(thrown instanceof Error)) {
            try {
                log.failed(new CallFailure(CallPhase.RESOLVE, StatesWritten.NONE, thrown));
            } catch (Error fatal) {
                RootCall.failed(observed, CallPhase.RESOLVE, StatesWritten.NONE, fatal);
                throw fatal;
            }
        }
        RootCall.failed(observed, CallPhase.RESOLVE, StatesWritten.NONE, thrown);
    }

    /**
     * A reevaluation that could not read its entity's state or evaluate its watch, or an advance that could not read
     * its entity's state or the automatic edges of that state, as {@code request} says: an abort in RESOLVE that
     * says which {@code work} threw and carries the failure, unwrapped from CompletionException and
     * ExecutionException. Its caller has already interrupted the thread again for an InterruptedException that the
     * getter, the watch or the graph threw.
     */
    static <E, S extends Enum<S>, T extends Enum<T>> TransitionAbortedException unresolved(
            DefaultStateMachine<E, S, T> machine, E entity, Optional<Observed> observed, CallRequest request,
            CallOrigin origin, Optional<Enum<?>> from, Subject.Work work, Throwable error) {
        Throwable cause = Unwrap.unwrap(error);
        AbortDetails details = new AbortDetails(machine.key(), entity, from, Optional.empty(), Optional.empty(),
                Optional.empty(), List.of(), List.of());
        MachineCall call = RootCall.callOf(machine, entity, observed, request, origin);
        return new TransitionAbortedException(call, CallPhase.RESOLVE, details, Subject.of(work).describeThrown(cause),
                cause);
    }

    /**
     * Rules in order; the first one wins. The view is fresh: outside any transaction it reads the getters. A peersOf
     * that returns null instead of a collection is refused with a NullPointerException that says so, before any
     * condition runs.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>, P, Q extends Enum<Q>, U extends Enum<U>> Optional<T>
            firstMatch(DefaultStateMachine<E, S, T> machine, WatchSpec<E, S, T, P, Q, U> watch, E entity) {
        Collection<? extends P> peers = watch.peersOf().apply(entity);
        if (peers == null) {
            throw new NullPointerException(
                    Subject.of(StateMember.PEERS_OF, machine.key(), watch.state()).describeNull());
        }
        PeerView<P, Q, U> view = DefaultPeerView.committed(machine.registry().machineFor(watch.peer()));
        for (WatchRule<E, S, T, P, Q, U> rule : watch.rules()) {
            if (rule.condition().condition().test(entity, peers, view)) {
                return Optional.of(rule.transition());
            }
        }
        return Optional.empty();
    }
}
