package io.github.graphmaquina.runtime;

import io.github.graphmaquina.api.CallOrigin;
import io.github.graphmaquina.api.CallRequest;
import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.api.MachineCall;
import io.github.graphmaquina.error.EligibilityCheckException;
import io.github.graphmaquina.error.TransitionAbortedException;
import io.github.graphmaquina.internal.Interrupts;
import io.github.graphmaquina.internal.Messages;
import io.github.graphmaquina.internal.Texts;
import java.util.Optional;

/**
 * The eligibility check of a machine, which {@link DefaultStateMachine#eligibility} runs: the admission of a root step
 * as {@link Steps#admit} runs it, in a transaction of its own that never commits, without the call around it. A check
 * is no call: it records no trail, logs no line of a call and tells no observer, and, whatever it answers or throws, it
 * writes no state, logs no hop, runs no action, hook, watch reaction or automatic attempt, starts no sub-machine and
 * runs no exit. It logs lines of its own instead, under {@code check=<id>} in place of {@code call=<id>}, as
 * {@link CallLog} says: at DEBUG a start line and a verdict line, or a failed one, and at TRACE the lines of the step
 * it admits. A synchronous guard may start one, of an entity that no enclosing call or check holds, as
 * {@link Reentrancy} says: it runs as any check, nested in the call or check of that guard.
 */
final class Checks {

    private Checks() { }

    /**
     * Whether {@code machine} admits {@code transition} for {@code entity} in the state it is in now, with
     * {@code input} as the operation input its guards read, empty when the check carries none. It is refused before it
     * starts: an identifier of another catalogue with IllegalArgumentException, as execute is, and a check that may not
     * start on this thread with ReentrantTransitionException, as {@link Reentrancy#requireCheckMayStart} says, which
     * runs the entity's identity function only for a check that a guard starts, and its identity's equals only when an
     * enclosing scope holds an entity of this machine, and lets what either throws propagate as it is; a check so
     * refused, or so failed, logs nothing. Then it runs as {@link #admitted} says, in a unit of work of its own, whose
     * deadline is the machine's counted from now. For a check that a guard started, the guard count of the enclosing
     * scope is held at 0 meanwhile, and restored by a store as the first statement of the finally. The application code
     * the engine runs for the check outside its own scope, which runs from the claim of the cell to its release, as
     * {@link Reentrancy} says, is, besides that identity function and equals, the log's backend, as the log reads its
     * levels and logs the start, verdict and failed lines, with the identity text and the failure reason that those
     * lines and {@link #failed} print: it runs in the enclosing scope, under that scope's rules, but as no guard does,
     * so it cannot start a check. The check belongs to the request of the call or check whose guard started it, when
     * one did; otherwise to {@code request}, as a choice check runs each of its candidates in one, or, when it is
     * empty, to a request of its own on the clock of {@code machine}, as {@link RequestScope} says.
     */
    static <E, S extends Enum<S>, T extends Enum<T>> Eligibility<E, S, T> check(
            DefaultStateMachine<E, S, T> machine, E entity, T transition, Optional<Object> input,
            Optional<RequestScope> request) {
        Transaction.requireTransition(machine.key(), transition);
        Reentrancy.Cell cell = Reentrancy.cell();
        Reentrancy.requireCheckMayStart(cell, machine, entity);
        UnitOfWork uow = new UnitOfWork(machine.registry().maxCascadeDepth(), machine.deadlineNanos());
        if (cell.top.isPresent()) {
            uow.request(cell.top.get().request());
        } else if (request.isPresent()) {
            uow.request(request.get());
        } else {
            uow.request(new RequestScope(machine.clock()));
        }
        UnitOfWork enclosing = cell.top.orElse(uow);
        int guards = enclosing.guards;
        enclosing.guards = 0;
        try {
            return admitted(cell, uow, machine, entity, transition, input);
        } finally {
            enclosing.guards = guards;
        }
    }

    /**
     * The check that {@link #check} let start, in {@code uow}. It opens its log, which logs its start line at DEBUG;
     * the root step runs as {@link Steps#admit} says, with that log, under the reentrancy marker and in a scope of its
     * own, {@code uow}, nested in the call or check whose guard started it, if any; the first statements of the finally
     * restore {@code cell} with stores before the contexts the step handed out are invalidated, whatever the step
     * throws. A step refused on the way is {@link Eligibility.Ineligible}, with the state it read and the reason, the
     * kind and the guard of the refusal; a step admitted is {@link Eligibility.Eligible}, with the state it read. The
     * verdict line is logged once the cell is restored, as an end line is; so is the failed line of the
     * {@link EligibilityCheckException} that {@link #failed} builds when the step throws anything but an Error, which
     * the check then throws, or the guard's own throwable that {@link Propagation#ofCheck} finds in its place. An
     * Error propagates as itself, with no failed line, whichever line of the log throws it. Anything else that the
     * backend throws is contained by the log, as {@link CallLog} says: it loses the line and changes nothing in the
     * check, except that an InterruptedException interrupts the thread again, as for a call, so that a later wait of
     * the check, for an asynchronous guard, ends as interrupted and fails the check.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> Eligibility<E, S, T> admitted(
            Reentrancy.Cell cell, UnitOfWork uow, DefaultStateMachine<E, S, T> machine, E entity, T transition,
            Optional<Object> input) {
        CallLog log = CallLog.openCheck();
        Transaction.Admission tx = new Transaction.Admission(machine.registry(), uow, machine.key(), entity,
                Optional.of(transition), () -> new MachineCall(machine.key(), entity, CallRequest.EXECUTE,
                        Optional.of(transition), CallOrigin.APPLICATION), Optional.empty(), log);
        if (log.debug()) {
            log.start(machine.key(), transition.name());
        }
        StepResult<S, T> step;
        boolean active = cell.active;
        Optional<UnitOfWork> top = cell.top;
        Reentrancy.enterCheck(cell, uow);
        try {
            try {
                step = Steps.admit(tx, machine, entity, transition, input);
            } finally {
                cell.active = active;
                cell.top = top;
                tx.invalidate();
            }
        } catch (Error fatal) {
            throw fatal;
        } catch (Throwable failure) {
            throw unanswered(log, tx, machine, entity, transition, failure);
        }
        Eligibility<E, S, T> verdict = verdict(entity, transition, step);
        if (log.debug()) {
            log.checked(verdict);
        }
        return verdict;
    }

    /**
     * What the check throws when its step threw {@code failure}, which is no Error: the
     * {@link EligibilityCheckException} that {@link #failed} builds, once its failed line is logged at DEBUG, unless
     * {@link Propagation#ofCheck} finds the guard's own throwable in its place, which is thrown from here.
     */
    private static RuntimeException unanswered(CallLog log, Transaction.Admission tx,
                                               DefaultStateMachine<?, ?, ?> machine, Object entity, Enum<?> transition,
                                               Throwable failure) {
        EligibilityCheckException unanswered = failed(tx, machine, entity, transition, failure);
        if (log.debug()) {
            log.checkFailed(unanswered);
        }
        Optional<Throwable> propagated = Propagation.ofCheck(machine, unanswered);
        if (propagated.isPresent()) {
            throw Propagation.<RuntimeException>rethrow(propagated.get());
        }
        return unanswered;
    }

    /** The answer for a step that was refused on the way, or admitted. */
    private static <E, S extends Enum<S>, T extends Enum<T>> Eligibility<E, S, T> verdict(
            E entity, T transition, StepResult<S, T> step) {
        if (step instanceof StepResult.Rejected<S, T> rejected) {
            return new Eligibility.Ineligible<>(entity, rejected.from(), transition, rejected.reason(),
                    rejected.kind(), rejected.guard());
        }
        return new Eligibility.Eligible<>(entity, step.from(), transition);
    }

    /**
     * What a check of {@code transition} for {@code entity} throws when its step threw {@code failure}, which is no
     * Error. For an abort of the check's own transaction: the state the abort names, or else the state the step read,
     * the abort's cause, if any, and as the reason the message the abort was built with, as
     * {@link Transaction.Admission#abortReason} keeps it, or the reason below when it kept none. For anything else,
     * which only engine code that calls into the application lets through: the state the step read, {@code failure}
     * itself as the cause, and the reason {@code the engine could not go on: <failure>}, the thread interrupted again
     * when {@code failure} is an InterruptedException, as {@link Transaction#classify} does. Each names the guard in
     * flight as {@link Transaction.Admission#guardInFlight} keeps it, and has the message
     * {@code eligibility of <ID> for <entity> <FROM> could not be decided: <reason>}. The entity is the reference
     * the step registered, {@code key#identity}, as the messages of a call's failures name it, or the key alone when
     * the step could not read the identity; the identity function does not run again here, where the cell is
     * restored. {@code ?} stands for a state the check did not read.
     */
    private static EligibilityCheckException failed(Transaction.Admission tx, DefaultStateMachine<?, ?, ?> machine,
                                                    Object entity, Enum<?> transition, Throwable failure) {
        Optional<Enum<?>> from;
        Optional<Throwable> cause;
        Optional<Throwable> guardFailure = Optional.empty();
        String reason;
        if (failure instanceof TransitionAbortedException abort && tx.owns(abort)) {
            from = abort.from().or(tx::readState);
            cause = Optional.ofNullable(abort.getCause());
            guardFailure = abort.guardFailure();
            reason = tx.abortReason().orElseGet(() -> stopped(abort));
        } else {
            Interrupts.keep(failure);
            from = tx.readState();
            cause = Optional.of(failure);
            reason = stopped(failure);
        }
        String named = tx.ref().map((EntityRef ref) -> ref.toString()).orElse(machine.key().toString());
        String message = "eligibility of " + transition.name() + " for " + named + " "
                + from.map((Enum<?> state) -> state.name()).orElse(Messages.UNKNOWN_TEXT)
                + " could not be decided: " + reason;
        return new EligibilityCheckException(machine.key(), entity, transition, from, tx.guardInFlight(), message,
                cause, guardFailure);
    }

    /** The reason of a failure that is no abort of the check: {@code the engine could not go on: <error>}. */
    private static String stopped(Throwable error) {
        return Messages.ENGINE_STOPPED_PREFIX + Texts.show(error);
    }
}
