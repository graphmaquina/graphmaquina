package io.github.graphmaquina.test;

import io.github.graphmaquina.api.ActionRef;
import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.api.HookRef;
import io.github.graphmaquina.api.RecoveryRule;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.HookName;
import io.github.graphmaquina.test.internal.Checks;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * Chainable, typed assertion over one declared edge of a graph, obtained from
 * {@link GraphAssert#transition(Enum, Enum)}. Every expectation reads a declared field of the
 * {@link TransitionSpec}; none of them runs the edge's action, guards or hook, so a graph whose callbacks
 * would fail if invoked can still be inspected in full, its recovery rules included. Timeout, the classes of
 * the edge's own {@code failsOn}, the recovery rules and the after-commit hook are checked directly,
 * independently of any graphical exporter.
 *
 * @param <E> entity type of the machine
 * @param <S> state enum of the machine
 * @param <T> transition identifier enum of the machine
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class TransitionAssert<E, S extends Enum<S>, T extends Enum<T>> {

    private final ViewContext context;
    private final TransitionSpec<E, S, T> actual;

    /** The destination this identifier reaches from this origin; the only reading of a target there is. */
    public TransitionAssert<E, S, T> hasTarget(@NonNull S expected) {
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.TARGET, expected, actual);
        Checks.equal(context, FixedProperty.TARGET, expected, spec.to());
        return this;
    }

    public TransitionAssert<E, S, T> isAction() {
        return hasKind(TransitionKind.ACTION);
    }

    public TransitionAssert<E, S, T> isMove() {
        return hasKind(TransitionKind.MOVE);
    }

    public TransitionAssert<E, S, T> hasActionNamed(@NonNull ActionName expected) {
        Optional<ActionName> wanted = Optional.of(expected);
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.ACTION, wanted, actual);
        Checks.equal(context, FixedProperty.ACTION, wanted, spec.action().map(ActionRef::name));
        return this;
    }

    public TransitionAssert<E, S, T> hasNoAction() {
        Optional<ActionName> wanted = Optional.empty();
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.ACTION, wanted, actual);
        Checks.equal(context, FixedProperty.ACTION, wanted, spec.action().map(ActionRef::name));
        return this;
    }

    /**
     * Asks the action itself, never {@link TransitionSpec#isAsync()}, which is also true for a synchronous
     * action under an asynchronous guard.
     */
    public TransitionAssert<E, S, T> hasAsyncAction() {
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.ASYNC_ACTION, Boolean.TRUE, actual);
        Checks.equal(context, FixedProperty.ASYNC_ACTION, Boolean.TRUE,
                spec.action().isPresent() && spec.action().get().isAsync());
        return this;
    }

    /** The mirror of {@link #hasAsyncAction()}: an action is present and it is synchronous. */
    public TransitionAssert<E, S, T> hasSyncAction() {
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.SYNC_ACTION, Boolean.TRUE, actual);
        Checks.equal(context, FixedProperty.SYNC_ACTION, Boolean.TRUE,
                spec.action().isPresent() && !spec.action().get().isAsync());
        return this;
    }

    /** Compares names and asynchrony in declaration order, keeping duplicates. */
    public TransitionAssert<E, S, T> hasGuardsExactly(GuardExpectation... expected) {
        List<GuardExpectation> wanted = List.of(expected);
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.GUARDS, wanted, actual);
        Checks.equal(context, FixedProperty.GUARDS, wanted, guardsOf(spec));
        return this;
    }

    public TransitionAssert<E, S, T> hasNoGuards() {
        List<GuardExpectation> wanted = List.of();
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.GUARDS, wanted, actual);
        Checks.equal(context, FixedProperty.GUARDS, wanted, guardsOf(spec));
        return this;
    }

    /**
     * The identifier of the fallback recovery edge, {@code onFailure}, which is resolved from this edge's own origin.
     * The recovery edges that the edge's recovery rules name are not compared here, but by
     * {@link #recoversExactly(List)}.
     */
    public TransitionAssert<E, S, T> hasFailureTransition(@NonNull T expected) {
        Optional<T> wanted = Optional.of(expected);
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.FAILURE_TRANSITION, wanted, actual);
        Checks.equal(context, FixedProperty.FAILURE_TRANSITION, wanted, spec.onFailure());
        return this;
    }

    public TransitionAssert<E, S, T> hasNoFailureTransition() {
        Optional<T> wanted = Optional.empty();
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.FAILURE_TRANSITION, wanted, actual);
        Checks.equal(context, FixedProperty.FAILURE_TRANSITION, wanted, spec.onFailure());
        return this;
    }

    /**
     * Compares the classes the edge's own {@code failsOn} declares, in order and without widening to subclasses. The
     * classes a recovery rule lists are not among them: {@link #recoversExactly(List)} compares them.
     */
    @SafeVarargs
    public final TransitionAssert<E, S, T> failsOnExactly(Class<? extends Throwable>... expected) {
        List<Class<? extends Throwable>> declared = new ArrayList<>();
        for (Class<? extends Throwable> type : expected) {
            declared.add(type);
        }
        List<Class<? extends Throwable>> wanted = List.copyOf(declared);
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.FAILS_ON, wanted, actual);
        Checks.equal(context, FixedProperty.FAILS_ON, wanted, spec.failsOn());
        return this;
    }

    /**
     * Compares the edge's recovery rules with {@code expected}, exactly and in declaration order: each rule's
     * failure kind, recovery identifier and {@code failsOn} classes, all compared by identity and the classes in
     * their own order. The engine does not select by that order, but the expectation keeps it, as the declaration
     * does. An edge without rules matches only an empty list.
     *
     * @param expected the rules the edge must declare, in declaration order
     * @return this view
     */
    public TransitionAssert<E, S, T> recoversExactly(@NonNull List<RecoveryRule<T>> expected) {
        List<RecoveryRule<T>> wanted = List.copyOf(expected);
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.RECOVERY_RULES, wanted, actual);
        Checks.equal(context, FixedProperty.RECOVERY_RULES, wanted, spec.recoveryRules());
        return this;
    }

    public TransitionAssert<E, S, T> hasTimeout(@NonNull Duration expected) {
        Optional<Duration> wanted = Optional.of(expected);
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.TIMEOUT, wanted, actual);
        Checks.equal(context, FixedProperty.TIMEOUT, wanted, spec.timeout());
        return this;
    }

    public TransitionAssert<E, S, T> hasNoTimeout() {
        Optional<Duration> wanted = Optional.empty();
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.TIMEOUT, wanted, actual);
        Checks.equal(context, FixedProperty.TIMEOUT, wanted, spec.timeout());
        return this;
    }

    public TransitionAssert<E, S, T> hasHookNamed(@NonNull HookName expected) {
        Optional<HookName> wanted = Optional.of(expected);
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.HOOK, wanted, actual);
        Checks.equal(context, FixedProperty.HOOK, wanted, spec.afterCommit().map(HookRef::name));
        return this;
    }

    public TransitionAssert<E, S, T> hasNoHook() {
        Optional<HookName> wanted = Optional.empty();
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.HOOK, wanted, actual);
        Checks.equal(context, FixedProperty.HOOK, wanted, spec.afterCommit().map(HookRef::name));
        return this;
    }

    /** The graph declares the edge as automatic: an advance of an entity in its origin may take it. */
    public TransitionAssert<E, S, T> isAutomatic() {
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.AUTOMATIC, Boolean.TRUE, actual);
        Checks.equal(context, FixedProperty.AUTOMATIC, Boolean.TRUE, spec.automatic());
        return this;
    }

    /** The mirror of {@link #isAutomatic()}: only a request for its identifier takes the edge. */
    public TransitionAssert<E, S, T> isManual() {
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.AUTOMATIC, Boolean.FALSE, actual);
        Checks.equal(context, FixedProperty.AUTOMATIC, Boolean.FALSE, spec.automatic());
        return this;
    }

    /**
     * The graph declares the edge as a gate: a self-loop that only a check asks, which a request of its identifier
     * never takes.
     */
    public TransitionAssert<E, S, T> isGate() {
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.GATE, Boolean.TRUE, actual);
        Checks.equal(context, FixedProperty.GATE, Boolean.TRUE, spec.gate());
        return this;
    }

    /** The graph declares the edge as external: one that another system takes, and this machine never does. */
    public TransitionAssert<E, S, T> isExternal() {
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.EXTERNAL, Boolean.TRUE, actual);
        Checks.equal(context, FixedProperty.EXTERNAL, Boolean.TRUE, spec.external());
        return this;
    }

    /**
     * The edge's fallback {@code onFailure} route is a continuing one, so a chain of automatic attempts goes on after
     * its recovery edge. An edge without a fallback route does not satisfy it.
     */
    public TransitionAssert<E, S, T> onFailureContinues() {
        TransitionSpec<E, S, T> spec = Checks.subject(
                context, FixedProperty.FAILURE_ROUTE_CONTINUES, Boolean.TRUE, actual);
        Checks.equal(context, FixedProperty.FAILURE_ROUTE_CONTINUES, Boolean.TRUE,
                spec.onFailure().isPresent() && spec.onFailureContinues());
        return this;
    }

    /**
     * The edge declares a recovery rule for {@code kind} and that rule is a continuing one. The kind is compared by
     * identity, and a failure names the kinds the edge's rules do declare when it declares none for {@code kind}.
     */
    public TransitionAssert<E, S, T> recoveryContinues(@NonNull Class<? extends FailureKind> kind) {
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.RECOVERY_CONTINUES, kind, actual);
        Optional<RecoveryRule<T>> rule = spec.recoveryRules().stream()
                .filter((RecoveryRule<T> candidate) -> candidate.kind() == kind)
                .findFirst();
        if (rule.isEmpty()) {
            Checks.fail(context, FixedProperty.RECOVERY_RULE, kind,
                    spec.recoveryRules().stream().map(RecoveryRule::kind).toList());
        }
        Checks.equal(context, new CheckedProperty.RecoveryContinues(kind), Boolean.TRUE,
                rule.orElseThrow().continueChain());
        return this;
    }

    private TransitionAssert<E, S, T> hasKind(TransitionKind expected) {
        TransitionSpec<E, S, T> spec = Checks.subject(context, FixedProperty.KIND, expected, actual);
        Checks.equal(context, FixedProperty.KIND, expected, spec.kind());
        return this;
    }

    private static <E, S extends Enum<S>, T extends Enum<T>> List<GuardExpectation> guardsOf(
            TransitionSpec<E, S, T> spec) {
        return spec.guards().stream()
                .map(guard -> new GuardExpectation(guard.name(), guard.isAsync()))
                .toList();
    }
}
