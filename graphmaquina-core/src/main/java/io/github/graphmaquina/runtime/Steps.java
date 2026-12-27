package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.CallPhase;
import io.github.graphmaquina.api.FlowEntry;
import io.github.graphmaquina.api.GuardRef;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.api.SubmachineSpec;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.error.CallFailedException;
import io.github.graphmaquina.error.StateMachineException;
import io.github.graphmaquina.internal.EdgeTexts;
import io.github.graphmaquina.internal.Interrupts;
import io.github.graphmaquina.internal.Subject;
import io.github.graphmaquina.internal.Texts;
import io.github.graphmaquina.name.GuardName;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import lombok.RequiredArgsConstructor;

/**
 * One step of a call, the root's, a cascade's or an exit's: the state read, the edge resolved from it, then, with the
 * step's frame pushed, the guards, the hop and the action, or the rejection. A root step can also only admit, as
 * {@link #admit} says: the same path, stopped once its guards passed. The binding check and the exits of a machine
 * that takes part in a binding are {@link Submachines}'; the action is {@link Actions}'.
 */
final class Steps {

    /** How a guard ended with a throwable, in the words the message of the abort says it with. */
    @RequiredArgsConstructor
    enum GuardEnd {
        /** Its test call threw. */
        THREW("threw"),
        /** The stage it returned completed with it. */
        COMPLETED("failed:");

        private final String description;
    }

    private Steps() { }

    /**
     * The exit a {@link #step} runs: the bound node it leaves, which is its source, and the child whose terminal state
     * selected it.
     */
    record ExitOf(Enum<?> node, EntityRef child) { }

    /**
     * One step requested by the call, a cascade or a watch, never the exit of a sub-machine: resolve (current state,
     * identifier) exactly once, guards, annotate, execute, failure route. A machine that takes part in a binding takes
     * {@link #step} instead, which checks its bindings and runs its exits too; any other pays one field read for that.
     * When the root's own step throws once it has read its state, it records that state and its edge for
     * {@link Transaction#classify}. The root's own step hands the reference it registered to the call's log, which
     * prints it. A call that logs at TRACE logs the edge the step resolved, or that it found none, at the step's depth.
     * {@code input} is the operation input of the call, empty when it has none; a cascade passes none. The contexts
     * hand it out as it is.
     */
    static <E, S extends Enum<S>, T extends Enum<T>> StepResult<S, T> transition(
            Transaction tx, DefaultStateMachine<E, S, T> machine, E entity, T id, int depth, Optional<Object> input) {
        return transition(tx, machine, entity, id, depth, input, false);
    }

    /**
     * The root step of {@code entity} for {@code id} in admit-only mode: the very path that
     * {@link #transition(Transaction, DefaultStateMachine, Object, Enum, int, Optional)} and {@link #step} run, at
     * depth 0. The entity is registered and its state read; for a machine that takes part in a binding, its bindings
     * are checked; its edge is resolved and a reserved exit refused; then, with the step's frame pushed, its guards
     * run in order, each noted as the guard in flight, as {@link Transaction#guarding} says, right before it is
     * evaluated: a {@link Transaction.Admission} keeps it. The step stops there: it logs no hop, runs no action and
     * calls for no exit, and the call does not enter ACTION. Returns the rejection of
     * a step refused on the way or, once every guard passed, {@link StepResult.Applied} with the state read,
     * {@code id} and the destination of the edge, which here means admitted, nothing ran. A step that throws once it
     * has read its state records that state and its edge as the root's own step does.
     */
    static <E, S extends Enum<S>, T extends Enum<T>> StepResult<S, T> admit(
            Transaction.Admission tx, DefaultStateMachine<E, S, T> machine, E entity, T id, Optional<Object> input) {
        return transition(tx, machine, entity, id, 0, input, true);
    }

    /**
     * {@link #transition(Transaction, DefaultStateMachine, Object, Enum, int, Optional)} or, when {@code admitOnly},
     * the same step stopped once its guards passed, as {@link #admit} says.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> StepResult<S, T> transition(
            Transaction tx, DefaultStateMachine<E, S, T> machine, E entity, T id, int depth, Optional<Object> input,
            boolean admitOnly) {
        if (machine.hasBindings()) {
            return step(tx, machine, entity, id, depth, input, Optional.empty(), admitOnly);
        }
        Transaction.requireTransition(machine.key(), id);
        EntityRef ref = register(tx, machine, entity, id, depth);
        S from = stateOf(tx, machine, ref, entity, id, depth, Optional.empty());
        try {
            Optional<TransitionSpec<E, S, T>> selected = machine.definition().findTransition(from, id);
            if (selected.isEmpty() || !takes(selected.get(), admitOnly)) {
                return noTransition(tx, machine, ref, from, id, depth, Optional.empty());
            }
            TransitionSpec<E, S, T> transition = selected.orElseThrow();
            if (tx.log().trace()) {
                tx.log().trace(depth, resolved(ref, transition, Optional.empty()));
            }
            return runEdge(tx, machine, ref, entity, from, transition, depth, input, Optional.empty(), admitOnly);
        } catch (Error fatal) {
            throw fatal;
        } catch (Throwable e) {
            if (depth == 0) {
                tx.recordRootStep(from, id, selectedDestination(machine, from, id));
            }
            throw e;
        }
    }

    /**
     * One step of a machine that takes part in a binding: read the state, check the bindings of a sub-machine,
     * resolve (current state, identifier) exactly once, answer an edge it does not take as no edge, refuse a reserved
     * exit, then guards, annotate, execute and failure route as {@link #runEdge} says; then, once the step's frame is
     * popped, the exits it calls for, as {@link Submachines#exits} says. {@code exitOf} is the captured bound node
     * whose exit this step runs, with the child whose terminal state selected it: the node supplies the source instead
     * of rereading the parent's getter, and grants reserved-exit privilege only at that source; the child is what the
     * step's resolved line names. It is empty for any other step. For a machine that no graph binds as a sub-machine,
     * the binding check is one test of an empty list, and for one whose own graph binds none, the reserved-exit check
     * is one field read. When the root's own step throws once it has read its state, it records that state and its
     * edge for {@link Transaction#classify}. The root's own step hands the reference it registered to the call's log,
     * which prints it. A call that logs at TRACE logs what the binding check found, the binding that holds the child
     * or the reason it is detached, then the edge the step resolved, or that it found none, at the step's depth.
     */
    static <E, S extends Enum<S>, T extends Enum<T>> StepResult<S, T> step(
            Transaction tx, DefaultStateMachine<E, S, T> machine, E entity, T id, int depth, Optional<Object> input,
            Optional<ExitOf> exitOf) {
        return step(tx, machine, entity, id, depth, input, exitOf, false);
    }

    /**
     * {@link #step(Transaction, DefaultStateMachine, Object, Enum, int, Optional, Optional)} or, when
     * {@code admitOnly}, the same step stopped once its guards passed, as {@link #admit} says, which calls for no exit.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> StepResult<S, T> step(
            Transaction tx, DefaultStateMachine<E, S, T> machine, E entity, T id, int depth, Optional<Object> input,
            Optional<ExitOf> exitOf, boolean admitOnly) {
        Transaction.requireTransition(machine.key(), id);
        EntityRef ref = register(tx, machine, entity, id, depth);
        S from = stateOf(tx, machine, ref, entity, id, depth, exitOf);
        try {
            Optional<Submachines.Holder> holder = Optional.empty();
            if (!machine.bindingsAsChild().isEmpty()) {
                Submachines.BindingCheck check = Submachines.checkBindings(tx, machine, ref, entity, from, id, depth);
                traceCheck(tx, ref, depth, check);
                if (check.detachedReason().isPresent()) {
                    return rejected(tx, machine, ref, from, id, Optional.empty(), depth, check.detachedReason().get(),
                            RejectionKind.DETACHED, Optional.empty(), exitOf);
                }
                holder = check.holder();
            }
            Optional<TransitionSpec<E, S, T>> selected = machine.definition().findTransition(from, id);
            if (selected.isEmpty() || !takes(selected.get(), admitOnly)) {
                return noTransition(tx, machine, ref, from, id, depth, exitOf);
            }
            TransitionSpec<E, S, T> transition = selected.orElseThrow();
            if (tx.log().trace()) {
                tx.log().trace(depth, resolved(ref, transition, exitOf));
            }
            if (exitOf.isEmpty() && isReservedExit(machine, from, id)) {
                return rejected(tx, machine, ref, from, id, Optional.of(transition.to()), depth,
                        id.name() + " leaves " + from.name() + " only when its sub-machine ends",
                        RejectionKind.RESERVED_EXIT, Optional.empty(), exitOf);
            }
            StepResult<S, T> result =
                    runEdge(tx, machine, ref, entity, from, transition, depth, input, exitOf, admitOnly);
            return admitOnly ? result : Submachines.exits(tx, machine, ref, entity, depth, result, holder);
        } catch (Error fatal) {
            throw fatal;
        } catch (Throwable e) {
            if (depth == 0) {
                tx.recordRootStep(from, id, selectedDestination(machine, from, id));
            }
            throw e;
        }
    }

    /**
     * Whether a step takes {@code edge} once it selected it: never an external edge, which another system takes, and a
     * gate only when {@code admitOnly}, since only a check asks a gate. A step that does not take its edge answers as
     * if the state had none, as {@link #noTransition} says.
     */
    private static boolean takes(TransitionSpec<?, ?, ?> edge, boolean admitOnly) {
        return !edge.external() && (admitOnly || !edge.gate());
    }

    /**
     * Registers the entity of a step in the unit of work under its machine's identity; the root's own step hands the
     * reference to the call's log, which prints it. An identity that cannot be read aborts the root's step as
     * {@link Transaction#unread} says; nested, what it threw propagates as it is.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> EntityRef register(
            Transaction tx, DefaultStateMachine<E, S, T> machine, E entity, T id, int depth) {
        try {
            EntityRef ref = tx.uow().register(machine.refOf(entity));
            if (depth == 0 && tx.log().debug()) {
                tx.log().entity(ref);
            }
            return ref;
        } catch (Error fatal) {
            throw fatal;
        } catch (Throwable e) {
            if (depth > 0) {
                throw e;
            }
            throw tx.unread(machine, entity, id, e);
        }
    }

    /**
     * The state a step starts from: the bound node that {@code exitOf} names for an exit, its current state for any
     * other step. A state that cannot be read aborts the root's step as {@link Transaction#unread} says; nested, what
     * reading it threw propagates as it is.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> S stateOf(
            Transaction tx, DefaultStateMachine<E, S, T> machine, EntityRef ref, E entity, T id, int depth,
            Optional<ExitOf> exitOf) {
        try {
            return exitOf.isPresent()
                    ? machine.key().states().cast(exitOf.get().node()) : currentState(tx, machine, ref, entity);
        } catch (Error fatal) {
            throw fatal;
        } catch (Throwable e) {
            if (depth > 0) {
                throw e;
            }
            throw tx.unread(machine, entity, id, e);
        }
    }

    /**
     * The destination of the edge a root step that threw had selected for {@code (from, id)}, looked up again for its
     * abort: a definition answers the same edge for the same key every time. Empty when the definition declares none,
     * and when the lookup itself throws, as it does for a state of another enum, which only a getter that broke its
     * type returns.
     */
    static <E, S extends Enum<S>, T extends Enum<T>> Optional<Enum<?>> selectedDestination(
            DefaultStateMachine<E, S, T> machine, S from, T id) {
        try {
            Optional<TransitionSpec<E, S, T>> edge = machine.definition().findTransition(from, id);
            return edge.isPresent() ? Optional.of(edge.get().to()) : Optional.empty();
        } catch (Exception lookup) {
            return Optional.empty();
        }
    }

    /**
     * Logs at TRACE what the binding check of the step of {@code ref} found: the reason the child is detached, or the
     * binding that holds it, with its parent; nothing for a free child.
     */
    private static void traceCheck(Transaction tx, EntityRef ref, int depth, Submachines.BindingCheck check) {
        if (check.detachedReason().isPresent()) {
            if (tx.log().trace()) {
                tx.log().trace(depth, "detached " + CallLog.show(ref)
                        + LogField.showReason(check.detachedReason().get()));
            }
        } else if (check.holder().isPresent() && tx.log().trace()) {
            tx.log().trace(depth, "binding " + CallLog.show(ref)
                    + LogField.showParent(check.holder().get().parent())
                    + LogField.showNode(check.holder().get().binding().spec().state()));
        }
    }

    /**
     * A step whose state and identifier select no edge it takes, as {@link #takes} says: rejected, with the reason the
     * state's policy gives, as {@link #rejected} says, once a call that logs at TRACE logged that the step found no
     * edge.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> StepResult<S, T> noTransition(
            Transaction tx, DefaultStateMachine<E, S, T> machine, EntityRef ref, S from, T id, int depth,
            Optional<ExitOf> exitOf) {
        if (tx.log().trace()) {
            tx.log().trace(depth, noEdge(ref, from, id));
        }
        return rejected(tx, machine, ref, from, id, Optional.empty(), depth,
                machine.definition().policy(from).reasonFor(id), RejectionKind.NO_TRANSITION, Optional.empty(), exitOf);
    }

    /** The text of the TRACE line of a step that found no edge: {@code no-edge <ref> <from> <T>}. */
    private static String noEdge(EntityRef ref, Enum<?> from, Enum<?> id) {
        return "no-edge " + CallLog.show(ref) + " " + from.name() + " " + id.name();
    }

    /**
     * The text of the TRACE line of a step that resolved {@code edge}:
     * {@code resolved <ref> <from> -<T>-> <to> kind=<kind>[ exit-of=<child>]}, the child only for an exit.
     */
    private static String resolved(EntityRef ref, TransitionSpec<?, ?, ?> edge, Optional<ExitOf> exitOf) {
        return "resolved " + CallLog.show(ref) + " " + EdgeTexts.describe(edge.from(), edge.transition(), edge.to())
                + LogField.showKind(edge.kind())
                + (exitOf.isPresent() ? " exit-of=" + CallLog.show(exitOf.get().child()) : "");
    }

    /**
     * The selected edge of a {@link #transition} or a {@link #step}, with the step's frame pushed until it ends:
     * guards, annotate, execute, failure route. The hop is logged as {@link #appendHop} says. When
     * {@code admitOnly}, the guards alone: each is noted as the guard in flight, as {@link Transaction#guarding}
     * says, right before it is evaluated, and once every guard passed the step returns {@link StepResult.Applied}
     * before the call enters ACTION, with nothing run; a step that executes notes no guard. Once the guards of the
     * root's own step passed, it throws the refusal its transaction holds, if any, as
     * {@link Transaction#checkRootAction} says, before the call enters ACTION.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> StepResult<S, T> runEdge(
            Transaction tx, DefaultStateMachine<E, S, T> machine, EntityRef ref, E entity, S from,
            TransitionSpec<E, S, T> transition, int depth, Optional<Object> input, Optional<ExitOf> exitOf,
            boolean admitOnly) {
        UnitOfWork uow = tx.uow();
        uow.push(ref, transition);
        try {
            if (depth == 0 && !transition.guards().isEmpty()) {
                tx.enter(CallPhase.GUARD);
            }
            for (GuardRef<E, S, T> guard : transition.guards()) {
                DefaultGuardContext<E, S, T> guardContext =
                        new DefaultGuardContext<>(tx, machine, entity, transition, depth, input, Optional.of(ref));
                tx.track(guardContext);
                if (admitOnly) {
                    tx.guarding(guard.name());
                }
                GuardResult verdict = evaluateGuard(tx, machine, ref, transition, depth, guard, guardContext);
                if (verdict instanceof GuardResult.Reject reject) {
                    return rejected(tx, machine, ref, from, transition.transition(), Optional.of(transition.to()),
                            depth, reject.reason(), RejectionKind.GUARD, Optional.of(guard.name()), exitOf);
                }
            }
            // An admit-only step stops once its guards passed: no ACTION, no hop, no action. Sharing the last return
            // keeps this method's bytecode under 325 bytes, C2's FreqInlineSize, as it was without the mode.
            if (!admitOnly) {
                if (depth == 0) {
                    tx.checkRootAction();
                    tx.enter(CallPhase.ACTION);
                }
                int savepoint = uow.savepoint();
                appendHop(tx, machine, ref, entity, transition, depth, false, Optional.empty());
                if (transition.action().isPresent()) {
                    return Actions.runAction(tx, machine, ref, entity, transition, depth, savepoint, input);
                }
            }
            return new StepResult.Applied<>(from, transition.transition(), transition.to());
        } finally {
            uow.pop();
        }
    }

    /**
     * Whether {@code id} is an exit of the sub-machine bound to {@code from} in the machine's own graph (spec R4), so
     * that a request for it from {@code from} is refused. A machine whose graph binds no sub-machine pays one field
     * read.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> boolean isReservedExit(
            DefaultStateMachine<E, S, T> machine, S from, T id) {
        if (!machine.bindsSubmachines()) {
            return false;
        }
        Optional<SubmachineSpec<E, S, T, ?, ?, ?>> binding = machine.definition().submachine(from);
        return binding.isPresent() && binding.get().exits().containsValue(id);
    }

    /**
     * Logs the hop of {@code entity} along {@code edge}. When the edge enters a state of the machine's own graph that
     * holds a sub-machine, the start of that child follows right after it, as {@link Submachines#start} says; a
     * machine whose graph binds no sub-machine pays one field read. Both entries sit after the savepoint the caller
     * took, so a rollback to it drops them together. {@code stopsChain} is true only on the hop of a failure route that
     * does not continue the automatic chain. {@code recovery} is present only on the hop of a failure route in
     * a call that records its trail: it goes on the hop's mark as soon as the hop is marked, before the child starts,
     * so a start that aborts leaves the hop in the trail with what it recovered from.
     */
    static <E, S extends Enum<S>, T extends Enum<T>> void appendHop(Transaction tx,
                                                                    DefaultStateMachine<E, S, T> machine,
                                                                    EntityRef ref, E entity,
                                                                    TransitionSpec<E, S, T> edge, int depth,
                                                                    boolean stopsChain,
                                                                    Optional<FlowEntry.Recovery> recovery) {
        UnitOfWork uow = tx.uow();
        uow.append(new LogEntry.Hop(ref, edge, depth, stopsChain));
        if (recovery.isPresent()) {
            uow.flow().orElseThrow().recovery(uow.savepoint() - 1, recovery.get());
        }
        if (machine.bindsSubmachines()) {
            Optional<SubmachineSpec<E, S, T, ?, ?, ?>> binding = machine.definition().submachine(edge.to());
            if (binding.isPresent()) {
                Submachines.start(tx, machine, ref, edge, depth, machine, ref, entity, binding.get());
            }
        }
    }

    /**
     * Sync guards run inline, as {@link #syncVerdict} says; async ones return a stage that is awaited under the
     * transaction's deadline, as {@link #asyncVerdict} says. For whatever the guard throws or completes its stage
     * with, an Error inside the stage included, the engine throws what {@link #guardFailure} says: a library exception
     * of another call is a cause like any other. An InterruptedException that the guard throws on the calling thread
     * interrupts the thread again; one that completes its stage leaves the thread as it is. An Error thrown as itself
     * propagates. A verdict is logged at TRACE with the time the guard took; a guard that throws logs none.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> GuardResult evaluateGuard(
            Transaction tx, DefaultStateMachine<E, S, T> machine, EntityRef ref, TransitionSpec<E, S, T> transition,
            int depth, GuardRef<E, S, T> guard, DefaultGuardContext<E, S, T> ctx) {
        long started = tx.log().trace() ? System.nanoTime() : 0L;
        GuardResult verdict = switch (guard) {
            case GuardRef.Sync<E, S, T> sync -> syncVerdict(tx, machine, ref, transition, depth, sync, ctx);
            case GuardRef.Async<E, S, T> async -> asyncVerdict(tx, machine, ref, transition, depth, async, ctx,
                    Optional.of(transition.transition()), Optional.of(transition.to()));
        };
        if (verdict == null) {
            throw tx.abort(machine, ref, transition.from(), Optional.of(transition.transition()),
                    Optional.of(transition.to()), Optional.empty(), depth,
                    Subject.of(guard.name()).describeNull(), Optional.empty());
        }
        if (tx.log().trace()) {
            String said = verdict instanceof GuardResult.Reject reject
                    ? " REJECT" + LogField.showReason(reject.reason()) : " PASS";
            tx.log().trace(depth, CallLog.showGuard(guard.name()) + said + LogField.showElapsed(started));
        }
        return verdict;
    }

    /**
     * The verdict of the synchronous {@code guard}, which runs inline. Its test call alone is bracketed: the guard
     * count of the transaction's unit of work, the thread's innermost scope, goes up by one before it and back by a
     * store as the finally's first statement, so a check may start from the guard's own code, as {@link Reentrancy}
     * says, and from nothing the engine runs afterwards, such as the guard's failure while it is classified.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> GuardResult syncVerdict(
            Transaction tx, DefaultStateMachine<E, S, T> machine, EntityRef ref, TransitionSpec<E, S, T> transition,
            int depth, GuardRef.Sync<E, S, T> guard, DefaultGuardContext<E, S, T> ctx) {
        UnitOfWork uow = tx.uow();
        int guards = uow.guards;
        try {
            uow.guards = guards + 1;
            try {
                return guard.guard().test(ctx);
            } finally {
                uow.guards = guards;
            }
        } catch (Error fatal) {
            throw fatal;
        } catch (Throwable e) {
            throw testFailure(tx, machine, ref, transition, depth, guard, e);
        }
    }

    /**
     * What the engine throws for {@code e}, which the test call of {@code guard} threw on this thread and which is no
     * Error: for a null value its memo kept, the abort a guard that returns null gets, which carries no guard failure;
     * for anything else, the thread interrupted again when it is an InterruptedException, what {@link #guardFailure}
     * says.
     */
    private static StateMachineException testFailure(Transaction tx, DefaultStateMachine<?, ?, ?> machine,
                                                     EntityRef ref, TransitionSpec<?, ?, ?> transition, int depth,
                                                     GuardRef<?, ?, ?> guard, Throwable e) {
        if (e instanceof NullMemoValue nullMemo) {
            return tx.abort(machine, ref, transition.from(), Optional.of(transition.transition()),
                    Optional.of(transition.to()), Optional.empty(), depth, Subject.of(guard.name())
                            + " kept null for the memo key " + nullMemo.key().name(), Optional.empty());
        }
        Interrupts.keep(e);
        return guardFailure(tx, machine, ref, transition, depth, guard, GuardEnd.THREW, Unwrap.unwrap(e));
    }

    /**
     * The verdict of the asynchronous {@code guard}: the stage it returns, awaited under the transaction's deadline,
     * where {@code id} and {@code to} name the edge in the aborts. A null stage, a null verdict and a wait that timed
     * out, was interrupted or was refused abort the call, the last three poisoning it at once when nested. Its test
     * call runs on this thread unbracketed, unlike a synchronous guard's, so no check may start from it.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> GuardResult asyncVerdict(
            Transaction tx, DefaultStateMachine<E, S, T> machine, EntityRef ref, TransitionSpec<E, S, T> transition,
            int depth, GuardRef.Async<E, S, T> guard, DefaultGuardContext<E, S, T> ctx, Optional<Enum<?>> id,
            Optional<Enum<?>> to) {
        CompletionStage<GuardResult> stage;
        try {
            stage = guard.guard().test(ctx);
        } catch (Error fatal) {
            throw fatal;
        } catch (Throwable e) {
            throw testFailure(tx, machine, ref, transition, depth, guard, e);
        }
        if (stage == null) {
            throw tx.abort(machine, ref, transition.from(), id, to, Optional.empty(), depth,
                    Subject.of(guard.name()).describeNullStage(), Optional.empty());
        }
        try {
            Optional<GuardResult> result = Actions.await(tx, machine, ref, transition.from(), id, to, guard.name(),
                    stage, tx.uow().deadlineNanos());
            if (result.isEmpty()) {
                throw tx.abort(machine, ref, transition.from(), id, to, Optional.empty(), depth,
                        Subject.of(guard.name()).describeNull(), Optional.empty());
            }
            return result.orElseThrow();
        } catch (EngineAbort aborted) {
            throw tx.poisonIfNested(depth, aborted.abort());
        } catch (ActionFailure failure) {
            throw guardFailure(tx, machine, ref, transition, depth, guard, GuardEnd.COMPLETED, failure.getCause());
        }
    }

    /**
     * What the engine throws for a guard's exception: a failure of this call as {@link Transaction#poisonOr} says;
     * anything else, a library exception of another call included, an abort of the call in its current phase with it
     * as cause, which names the guard and what it threw, as {@link Transaction#guardAbort} says.
     */
    private static StateMachineException guardFailure(Transaction tx, DefaultStateMachine<?, ?, ?> machine,
                                                      EntityRef ref, TransitionSpec<?, ?, ?> transition, int depth,
                                                      GuardRef<?, ?, ?> guard, GuardEnd end, Throwable cause) {
        if (cause instanceof CallFailedException own && tx.owns(own)) {
            return tx.poisonOr(own);
        }
        return tx.guardAbort(machine, ref, transition.from(), Optional.of(transition.transition()),
                Optional.of(transition.to()), depth,
                Subject.of(guard.name()) + " " + end.description + " " + Texts.show(cause), guard.name(), cause);
    }

    /**
     * A rejection: at the root, the step's result; nested, an abort that poisons, whose message says whether it
     * happened inside a cascade or inside the exit of the node {@code exitOf} names.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> StepResult<S, T> rejected(
            Transaction tx, DefaultStateMachine<E, S, T> machine, EntityRef ref, S from, T id, Optional<S> to,
            int depth, String reason, RejectionKind kind, Optional<GuardName> guard, Optional<ExitOf> exitOf) {
        if (depth == 0) {
            return new StepResult.Rejected<>(from, id, reason, kind, guard);
        }
        // Not a switch, as in Transaction.statesWritten.
        String who;
        if (kind == RejectionKind.NO_TRANSITION) {
            who = "no such transition";
        } else if (kind == RejectionKind.GUARD) {
            who = CallLog.showGuard(guard.orElseThrow());
        } else if (kind == RejectionKind.DETACHED) {
            who = "detached sub-machine";
        } else {
            who = "reserved exit";
        }
        String inside = exitOf.isPresent() ? "the exit of " + exitOf.get().node().name() : "a cascade";
        throw tx.abort(machine, ref, from, Optional.of(id), to.map((S state) -> (Enum<?>) state), Optional.empty(),
                depth, "rejected inside " + inside + " by " + who + ": " + reason, Optional.empty());
    }

    /** The state of {@code entity}: its pending one in the unit of work, else what its machine's getter reads. */
    static <E, S extends Enum<S>, T extends Enum<T>> S currentState(Transaction tx,
                                                                     DefaultStateMachine<E, S, T> machine,
                                                                     EntityRef ref, E entity) {
        Optional<Enum<?>> pending = tx.uow().pendingState(ref);
        if (pending.isPresent()) {
            return machine.key().states().cast(pending.get());
        }
        return machine.readState(entity);
    }
}
