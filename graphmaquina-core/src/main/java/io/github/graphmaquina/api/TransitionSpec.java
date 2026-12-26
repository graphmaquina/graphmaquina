package io.github.graphmaquina.api;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.NonNull;

/**
 * One declared edge of the graph: where it starts, which identifier selects it, where it ends, and everything
 * the runtime needs to execute it. The constructor checks what one edge can check alone: onFailure, failsOn and
 * recovery rules need an action; no failure kind is declared by two recovery rules; no throwable type is declared by
 * two rules, or by a rule and also in failsOn, though failsOn may list one of its own types twice; and a timeout
 * needs an asynchronous action and must be positive; onFailureContinues needs an onFailure. The constructor without
 * {@code recoveryRules}, {@code automatic} and {@code onFailureContinues} declares no rules and neither flag.
 * That onFailure and every recovery rule name another edge leaving {@code from}, and that no two guards share a name,
 * are checked by the DSL when it builds the graph.
 *
 * @param <E> entity type
 * @param <S> state enum
 * @param <T> transition identifier enum
 * @param from origin state
 * @param transition identifier that selects this edge from {@code from}
 * @param to destination state
 * @param action the action to run, absent for a plain move
 * @param guards guards evaluated in declaration order
 * @param onFailure identifier of the fallback recovery edge, resolved from {@code from}: it takes a failure the action
 *     returns with a failure kind no recovery rule declares, or without one, and a throwable whose most specific
 *     declared type is one of failsOn; for a hand-built failsOn that holds an interface type, see the recoveryRules
 *     parameter
 * @param failsOn throwable types that turn an action's throwable into a domain failure, which takes onFailure unless a
 *     more specific type that a recovery rule declares accepts the throwable, for the types the DSL and RecoveryRule
 *     admit (an interface type in a hand-built failsOn can keep the win over a more specific rule type, as the
 *     recoveryRules parameter says); the throwable is unwrapped from CompletionException and ExecutionException first,
 *     and the engine never matches an Error, a CancellationException or a StateMachineException, whatever this list or
 *     a rule holds; the DSL also refuses those three and their subtypes, the supertypes Throwable, Exception and
 *     RuntimeException, and the wrappers CompletionException and ExecutionException (SG302). A StateMachineException
 *     from another call aborts the call with it as cause, and for a failure of the call itself the engine throws it as
 *     itself or, when the transaction is poisoned, the failure that poisoned the transaction;
 *     {@link io.github.graphmaquina.error.TransitionAbortedException} says what aborting the call means inside a
 *     cascade
 * @param timeout longest wait for the asynchronous action's stage, counted from when the action returns it; it only
 *     shortens the root's deadline, and {@code Duration.ofNanos(Long.MAX_VALUE)} or more sets no limit of its own
 * @param afterCommit hook run once this edge is committed
 * @param recoveryRules recovery rules declared on this edge, in declaration order: each names a failure kind, the
 *     identifier of a recovery edge and the throwable types it declares. A failure the action returns with a rule's
 *     kind takes that rule's recovery edge, resolved from {@code from}, and so does a throwable when the most specific
 *     type that accepts it, among the types of every rule and of failsOn, is one of the rule's; for the types the DSL
 *     and RecoveryRule admit, declaration order plays no part, while an interface type in a hand-built failsOn can keep
 *     the win over a more specific rule type, so that the order of its entries can change the route
 * @param automatic whether the graph declares this edge as automatic, as {@code automatic()} does in the DSL;
 *     {@link GraphDefinition#automaticFrom(Enum)} lists the automatic edges leaving a state
 * @param onFailureContinues whether the graph declares the {@code onFailure} route as a continuing one, as
 *     {@code onFailureAndContinue} does in the DSL; it needs an {@code onFailure}
 * @param gate whether the edge is a gate, as {@code gate()} declares it in the DSL: a self-loop that only a check asks,
 *     whose guards and state policy answer an eligibility check or a choice check as for any edge, while a request of
 *     its identifier is answered as if the state had no edge for it
 * @param external whether the edge is external, as {@code external()} declares it in the DSL: another system takes it,
 *     so it counts for the structure, reachability and cycles included, while this machine never takes it, and a
 *     request or a check of its identifier is answered as if the state had no edge for it. The DSL and the processor
 *     refuse the combinations the two kinds forbid (SG111, SG112, SG113, SG114); a definition assembled without the DSL
 *     is not checked
 */
public record TransitionSpec<E, S extends Enum<S>, T extends Enum<T>>(
        @NonNull S from, @NonNull T transition, @NonNull S to,
        @NonNull Optional<ActionRef<E, S, T>> action,
        @NonNull List<GuardRef<E, S, T>> guards,
        @NonNull Optional<T> onFailure,
        @NonNull List<Class<? extends Throwable>> failsOn,
        @NonNull Optional<Duration> timeout,
        @NonNull Optional<HookRef<E, S, T>> afterCommit,
        @NonNull List<RecoveryRule<T>> recoveryRules,
        boolean automatic, boolean onFailureContinues, boolean gate, boolean external) {

    public TransitionSpec {
        guards = List.copyOf(guards);
        failsOn = List.copyOf(failsOn);
        recoveryRules = List.copyOf(recoveryRules);
        if (action.isEmpty() && (onFailure.isPresent() || !failsOn.isEmpty())) {
            throw new IllegalArgumentException(where(from, transition, to)
                    + ": onFailure and failsOn are only allowed with an action");
        }
        if (onFailureContinues && onFailure.isEmpty()) {
            throw new IllegalArgumentException(where(from, transition, to) + ": onFailureContinues needs an onFailure");
        }
        if (action.isEmpty() && !recoveryRules.isEmpty()) {
            throw new IllegalArgumentException(where(from, transition, to)
                    + ": recovery rules are only allowed with an action");
        }
        if (timeout.isPresent() && !(action.isPresent() && action.get().isAsync())) {
            throw new IllegalArgumentException(where(from, transition, to)
                    + ": timeout is only allowed on an asynchronous action");
        }
        if (timeout.isPresent() && (timeout.get().isZero() || timeout.get().isNegative())) {
            throw new IllegalArgumentException(where(from, transition, to) + ": timeout must be positive");
        }
        if (!recoveryRules.isEmpty()) {
            requireDistinctRules(where(from, transition, to), recoveryRules, failsOn);
        }
    }

    /** How a refusal names the edge: {@code FROM -ID-> TO}; built only when a refusal needs it. */
    private static String where(Enum<?> from, Enum<?> transition, Enum<?> to) {
        return from.name() + " -" + transition.name() + "-> " + to.name();
    }

    /**
     * Refuses, for the edge {@code edgeText} names, a failure kind that two of {@code recoveryRules} declare, and a
     * throwable type that two rules declare or that a rule and {@code failsOn} both declare, in the rules' order.
     */
    private static <T extends Enum<T>> void requireDistinctRules(String edgeText, List<RecoveryRule<T>> recoveryRules,
                                                                 List<Class<? extends Throwable>> failsOn) {
        Set<Class<? extends FailureKind>> kinds = new HashSet<>();
        Set<Class<? extends Throwable>> ruleTypes = new HashSet<>();
        for (RecoveryRule<T> rule : recoveryRules) {
            if (!kinds.add(rule.kind())) {
                throw new IllegalArgumentException(edgeText + ": failure kind " + rule.kind().getName()
                        + " is declared by more than one recovery rule");
            }
            for (Class<? extends Throwable> type : rule.failsOn()) {
                // failsOn may repeat its own types; a rule's type may appear nowhere else on the edge.
                if (!ruleTypes.add(type) || failsOn.contains(type)) {
                    throw new IllegalArgumentException(edgeText + ": " + type.getName()
                            + " is declared more than once across recovery rules and failsOn");
                }
            }
        }
    }

    /**
     * Constructs an ordinary edge, neither a gate nor external, with the other components as the canonical constructor
     * takes them.
     *
     * @param from origin state
     * @param transition identifier that selects this edge from {@code from}
     * @param to destination state
     * @param action the action to run, absent for a plain move
     * @param guards guards evaluated in declaration order
     * @param onFailure identifier of the fallback recovery edge, resolved from {@code from}
     * @param failsOn throwable types that turn an action's throwable into a domain failure
     * @param timeout longest wait for the asynchronous action's stage
     * @param afterCommit hook run once this edge is committed
     * @param recoveryRules recovery rules declared on this edge, in declaration order
     * @param automatic whether the graph declares this edge as automatic
     * @param onFailureContinues whether the {@code onFailure} route is a continuing one
     */
    public TransitionSpec(S from, T transition, S to, Optional<ActionRef<E, S, T>> action,
                          List<GuardRef<E, S, T>> guards, Optional<T> onFailure,
                          List<Class<? extends Throwable>> failsOn, Optional<Duration> timeout,
                          Optional<HookRef<E, S, T>> afterCommit, List<RecoveryRule<T>> recoveryRules,
                          boolean automatic, boolean onFailureContinues) {
        this(from, transition, to, action, guards, onFailure, failsOn, timeout, afterCommit, recoveryRules, automatic,
                onFailureContinues, false, false);
    }

    /**
     * Constructs an edge with no recovery rules that is not automatic and whose onFailure does not continue.
     *
     * @param from origin state
     * @param transition identifier that selects this edge from {@code from}
     * @param to destination state
     * @param action the action to run, absent for a plain move
     * @param guards guards evaluated in declaration order
     * @param onFailure identifier of the fallback recovery edge, resolved from {@code from}; with no recovery rules,
     *     it takes every returned failure and a throwable admitted by failsOn
     * @param failsOn throwable types that turn an action's throwable into a domain failure
     * @param timeout longest wait for the asynchronous action's stage
     * @param afterCommit hook run once this edge is committed
     */
    public TransitionSpec(S from, T transition, S to, Optional<ActionRef<E, S, T>> action,
                          List<GuardRef<E, S, T>> guards, Optional<T> onFailure,
                          List<Class<? extends Throwable>> failsOn, Optional<Duration> timeout,
                          Optional<HookRef<E, S, T>> afterCommit) {
        this(from, transition, to, action, guards, onFailure, failsOn, timeout, afterCommit, List.of(), false,
                false, false, false);
    }

    public TransitionKind kind() {
        return action.isPresent() ? TransitionKind.ACTION : TransitionKind.MOVE;
    }

    public TransitionKey<S, T> key() {
        return new TransitionKey<>(from, transition);
    }

    /** The action is asynchronous, or some guard is. */
    public boolean isAsync() {
        if (action.isPresent() && action.get().isAsync()) {
            return true;
        }
        for (GuardRef<E, S, T> guard : guards) {
            if (guard.isAsync()) {
                return true;
            }
        }
        return false;
    }
}
