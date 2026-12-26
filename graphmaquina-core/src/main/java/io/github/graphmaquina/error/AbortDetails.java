package io.github.graphmaquina.error;

import io.github.graphmaquina.api.ActionRecord;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.internal.EdgeTexts;
import io.github.graphmaquina.internal.JournalSnapshot;
import io.github.graphmaquina.internal.Messages;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;
import java.util.List;
import java.util.Optional;
import lombok.NonNull;

/**
 * Common payload of every abort: what was being attempted, how far the cascade had gone, and which actions
 * managed to run. The state, the identifier and the destination are optional because an abort can happen before the
 * state was read or before any edge was resolved, and no destination is invented for a request that matched none. An
 * abort raised for the caller of a cascade or a peer read, such as a cycle, the depth limit, a failed cascade,
 * COLLECT's aggregate or a poisoned transaction, describes the caller's own step. One raised for the exit that the end
 * of a sub-machine calls for, a terminal state with no exit or the depth limit, describes the step that ended, which is
 * no longer in flight.
 *
 * @param key the machine that was running
 * @param entity the entity it was running on
 * @param from the state the entity was in, absent when the abort happened before it was read, because the entity's
 *     identity or state could not be read
 * @param transition the identifier of the step this abort describes, if the abort happened after reading it: the one
 *     the caller requested, the one the watch selected in a reevaluation or the automatic edge an advance tried, whose
 *     calls requested none, the one an action cascaded with, the exit that the terminal state of a sub-machine
 *     selected, or that of the failure route that took over a failed step; it can therefore differ from the
 *     identifier of the call, {@link io.github.graphmaquina.api.MachineCall#transition()}
 * @param to the destination of the resolved edge, present only once one was selected
 * @param action the action whose own run caused the abort, when one did; absent for a guard, a rejection, the watch
 *     chain limit, the automatic chain limit and an abort raised for the caller of a cascade or a peer read, even
 *     when that caller is a running action, and the abort the engine raises when its own code lets a failure
 *     through, which names no action even while one ran
 * @param cascadePathTexts the entities in flight, outermost first; the engine prints each as {@code key#id}, with
 *     {@code <toString threw <class name>>} in place of an id whose {@code toString()} throws anything but an Error,
 *     and as its machine key alone in the abort that poisons a cascade when printing threw an Error
 * @param journal the actions that ran, in order, with their status
 * @param guard the guard whose own throwable caused the abort, present only together with {@code guardFailure}
 * @param guardFailure what that guard threw, or completed its stage with, once unwrapped from CompletionException and
 *     ExecutionException; absent for every other abort, among them a guard that answered null or a null stage and a
 *     wait for a guard's stage that timed out, was interrupted or was refused, which the engine raises itself
 */
public record AbortDetails(@NonNull MachineKey<?, ?, ?> key, @NonNull Object entity, @NonNull Optional<Enum<?>> from,
                           @NonNull Optional<Enum<?>> transition, @NonNull Optional<Enum<?>> to,
                           @NonNull Optional<ActionName> action, @NonNull List<String> cascadePathTexts,
                           @NonNull List<ActionRecord> journal, @NonNull Optional<GuardName> guard,
                           @NonNull Optional<Throwable> guardFailure) {

    /** Copies the path and the journal, and refuses a guard without its failure or a failure without its guard. */
    public AbortDetails {
        cascadePathTexts = List.copyOf(cascadePathTexts);
        // The runtime's snapshot of a journal never changes: the aborts of a call share it instead of copying it.
        journal = journal instanceof JournalSnapshot ? journal : List.copyOf(journal);
        if (guard.isPresent() != guardFailure.isPresent()) {
            throw new IllegalArgumentException("a guard and its failure are present together or not at all");
        }
    }

    /** The details of an abort that no guard's own throwable caused. */
    public AbortDetails(MachineKey<?, ?, ?> key, Object entity, Optional<Enum<?>> from, Optional<Enum<?>> transition,
                        Optional<Enum<?>> to, Optional<ActionName> action, List<String> cascadePathTexts,
                        List<ActionRecord> journal) {
        this(key, entity, from, transition, to, action, cascadePathTexts, journal, Optional.empty(), Optional.empty());
    }

    /**
     * {@code FROM -ID-> TO}, each constant by its {@code name()}, never through a {@code toString()} the application
     * may override: only {@code FROM} when no identifier was read, {@code ?} in place of a state that was not read and
     * in place of a destination that was never selected.
     */
    public String describeEdge() {
        String origin = from.map(Enum::name).orElse(Messages.UNKNOWN_TEXT);
        if (transition.isEmpty()) {
            return origin;
        }
        return EdgeTexts.describe(origin, transition.get().name(), to.map(Enum::name).orElse(Messages.UNKNOWN_TEXT));
    }
}
