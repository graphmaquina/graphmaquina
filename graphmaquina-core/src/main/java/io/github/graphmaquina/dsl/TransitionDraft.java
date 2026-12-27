package io.github.graphmaquina.dsl;

import io.github.graphmaquina.api.ActionRef;
import io.github.graphmaquina.api.AsyncTransitionAction;
import io.github.graphmaquina.api.AsyncTransitionGuard;
import io.github.graphmaquina.api.CommitContext;
import io.github.graphmaquina.api.FailureKind;
import io.github.graphmaquina.api.GuardRef;
import io.github.graphmaquina.api.HookRef;
import io.github.graphmaquina.api.RecoveryRule;
import io.github.graphmaquina.api.TransitionAction;
import io.github.graphmaquina.api.TransitionGuard;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.internal.DiagnosticMessages;
import io.github.graphmaquina.internal.FailureKindName;
import io.github.graphmaquina.internal.FailureTypes;
import io.github.graphmaquina.internal.ListArgument;
import io.github.graphmaquina.internal.Subject;
import io.github.graphmaquina.internal.ThrowableName;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.name.HookName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * Draft of one edge, turned into a {@link TransitionSpec} when {@code endTransition()} closes it. Closing is
 * final, and a draft never closed is reported when the graph is built.
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class TransitionDraft<E, S extends Enum<S>, T extends Enum<T>> implements TransitionBuilder<E, S, T> {

    /**
     * One {@code recover(...)} call as it was declared, its list already copied. Kind validity, throwable validity
     * and duplicate declarations are checked when the edge closes, so their problems are reported at its position
     * instead of thrown by {@link RecoveryRule}.
     */
    private record DeclaredRecovery<T extends Enum<T>>(Class<? extends FailureKind> kind, T transition,
                                                       List<Class<? extends Throwable>> failsOn,
                                                       boolean continueChain) { }

    /** What an edge declares at most once, in the plural that a refusal counts. */
    @RequiredArgsConstructor
    private enum Single {
        ON_FAILURE("onFailure routes"),
        TIMEOUT("timeouts"),
        AUTOMATIC("automatic marks"),
        GATE("gate marks"),
        EXTERNAL("external marks");

        private final String description;
    }

    private final DefaultGraphBuilder<E, S, T> graph;
    private final S from;
    private final T transition;
    private final S to;
    /** The name given with the last action declared, never one inherited from an earlier declaration. */
    private Optional<ActionName> declaredActionName = Optional.empty();
    private Optional<TransitionAction<E, S, T>> syncAction = Optional.empty();
    private Optional<AsyncTransitionAction<E, S, T>> asyncAction = Optional.empty();
    private int actions;
    private final List<GuardDraft<E, S, T>> guards = new ArrayList<>();
    private Optional<T> onFailure = Optional.empty();
    private int onFailures;
    private boolean onFailureContinues;
    private final List<Class<? extends Throwable>> failsOn = new ArrayList<>();
    private final List<DeclaredRecovery<T>> recoveries = new ArrayList<>();
    private Optional<Duration> timeout = Optional.empty();
    private int timeouts;
    private int automatics;
    private int gates;
    private int externals;
    private Optional<HookRef<E, S, T>> afterCommit = Optional.empty();
    private boolean closed;

    @Override
    public TransitionDraft<E, S, T> action(@NonNull TransitionAction<E, S, T> action) {
        return declareAction(Optional.empty(), action);
    }

    @Override
    public TransitionDraft<E, S, T> action(@NonNull ActionName name, @NonNull TransitionAction<E, S, T> action) {
        return declareAction(Optional.of(name), action);
    }

    @Override
    public TransitionDraft<E, S, T> asyncAction(@NonNull AsyncTransitionAction<E, S, T> action) {
        return declareAsyncAction(Optional.empty(), action);
    }

    @Override
    public TransitionDraft<E, S, T> asyncAction(@NonNull ActionName name,
                                                @NonNull AsyncTransitionAction<E, S, T> action) {
        return declareAsyncAction(Optional.of(name), action);
    }

    /**
     * Every declaration is counted and the last one is stored, so a second action is reported at close and the
     * edge is refused rather than built with either one.
     */
    private TransitionDraft<E, S, T> declareAction(Optional<ActionName> name, TransitionAction<E, S, T> action) {
        requireOpen();
        actions++;
        declaredActionName = name;
        syncAction = Optional.of(action);
        return this;
    }

    private TransitionDraft<E, S, T> declareAsyncAction(Optional<ActionName> name,
                                                        AsyncTransitionAction<E, S, T> action) {
        requireOpen();
        actions++;
        declaredActionName = name;
        asyncAction = Optional.of(action);
        return this;
    }

    @Override
    public TransitionDraft<E, S, T> guard(@NonNull TransitionGuard<E, S, T> guard) {
        requireOpen();
        guards.add(new GuardDraft<>(Optional.empty(), Optional.of(guard), Optional.empty()));
        return this;
    }

    @Override
    public TransitionDraft<E, S, T> guard(@NonNull GuardName name, @NonNull TransitionGuard<E, S, T> guard) {
        requireOpen();
        guards.add(new GuardDraft<>(Optional.of(name), Optional.of(guard), Optional.empty()));
        return this;
    }

    @Override
    public TransitionDraft<E, S, T> asyncGuard(@NonNull AsyncTransitionGuard<E, S, T> guard) {
        requireOpen();
        guards.add(new GuardDraft<>(Optional.empty(), Optional.empty(), Optional.of(guard)));
        return this;
    }

    @Override
    public TransitionDraft<E, S, T> asyncGuard(@NonNull GuardName name, @NonNull AsyncTransitionGuard<E, S, T> guard) {
        requireOpen();
        guards.add(new GuardDraft<>(Optional.of(name), Optional.empty(), Optional.of(guard)));
        return this;
    }

    @Override
    public TransitionDraft<E, S, T> guard(@NonNull GuardName name, @NonNull TransitionGuard<E, S, T> guard,
                                          @NonNull List<Class<? extends Throwable>> propagates) {
        List<Class<? extends Throwable>> types = copied(propagates, ListArgument.PROPAGATES);
        requireOpen();
        guards.add(new GuardDraft<>(Optional.of(name), Optional.of(guard), Optional.empty(), types));
        return this;
    }

    @Override
    public TransitionDraft<E, S, T> asyncGuard(@NonNull GuardName name, @NonNull AsyncTransitionGuard<E, S, T> guard,
                                               @NonNull List<Class<? extends Throwable>> propagates) {
        List<Class<? extends Throwable>> types = copied(propagates, ListArgument.PROPAGATES);
        requireOpen();
        guards.add(new GuardDraft<>(Optional.of(name), Optional.empty(), Optional.of(guard), types));
        return this;
    }

    /** A copy of {@code declared}, the list given as {@code argument}, which refuses a null element. */
    private static List<Class<? extends Throwable>> copied(List<Class<? extends Throwable>> declared,
                                                           ListArgument argument) {
        List<Class<? extends Throwable>> types = new ArrayList<>(declared);
        for (Class<? extends Throwable> type : types) {
            Objects.requireNonNull(type, argument::describeNullElement);
        }
        return List.copyOf(types);
    }

    @Override
    public TransitionDraft<E, S, T> automatic() {
        requireOpen();
        automatics++;
        return this;
    }

    @Override
    public TransitionDraft<E, S, T> gate() {
        requireOpen();
        gates++;
        return this;
    }

    @Override
    public TransitionDraft<E, S, T> external() {
        requireOpen();
        externals++;
        return this;
    }

    @Override
    public TransitionDraft<E, S, T> onFailure(@NonNull T recovery) {
        return declareOnFailure(recovery, false);
    }

    @Override
    public TransitionDraft<E, S, T> onFailureAndContinue(@NonNull T recovery) {
        return declareOnFailure(recovery, true);
    }

    /** Both forms count as the edge's one onFailure; the flag is the one of the last declaration. */
    private TransitionDraft<E, S, T> declareOnFailure(T recovery, boolean continues) {
        requireOpen();
        graph.requireTransition(recovery);
        onFailures++;
        onFailure = Optional.of(recovery);
        onFailureContinues = continues;
        return this;
    }

    @Override
    public TransitionDraft<E, S, T> failsOn(@NonNull Class<? extends Throwable> type) {
        requireOpen();
        failsOn.add(type);
        return this;
    }

    /**
     * Copies the list once, refuses a null element in that copy, then the closed stage and the foreign identifier,
     * like {@code onFailure}. Everything else waits for {@code toSpec}.
     */
    @Override
    public TransitionDraft<E, S, T> recover(@NonNull Class<? extends FailureKind> kind, @NonNull T transition,
                                            @NonNull List<Class<? extends Throwable>> failsOn) {
        return declareRecovery(kind, transition, failsOn, false);
    }

    /** As {@code recover}, with a rule that continues the chain. */
    @Override
    public TransitionDraft<E, S, T> recoverAndContinue(@NonNull Class<? extends FailureKind> kind,
                                                       @NonNull T transition,
                                                       @NonNull List<Class<? extends Throwable>> failsOn) {
        return declareRecovery(kind, transition, failsOn, true);
    }

    private TransitionDraft<E, S, T> declareRecovery(Class<? extends FailureKind> kind, T transition,
                                                     List<Class<? extends Throwable>> failsOn, boolean continueChain) {
        List<Class<? extends Throwable>> types = copied(failsOn, ListArgument.FAILS_ON);
        requireOpen();
        graph.requireTransition(transition);
        recoveries.add(new DeclaredRecovery<>(kind, transition, types, continueChain));
        return this;
    }

    @Override
    public TransitionDraft<E, S, T> timeout(@NonNull Duration duration) {
        requireOpen();
        timeouts++;
        this.timeout = Optional.of(duration);
        return this;
    }

    @Override
    public TransitionDraft<E, S, T> afterCommit(@NonNull HookName name, @NonNull Consumer<? super E> hook) {
        requireOpen();
        return afterCommit(HookRef.of(name, hook));
    }

    @Override
    public TransitionDraft<E, S, T> afterCommitWith(@NonNull HookName name,
                                                    @NonNull BiConsumer<? super E, ? super CommitContext<S, T>> hook) {
        requireOpen();
        return afterCommit(new HookRef<>(name, hook));
    }

    private TransitionDraft<E, S, T> afterCommit(HookRef<E, S, T> hook) {
        if (afterCommit.isPresent()) {
            throw new IllegalStateException(
                    where() + " already declares afterCommit(" + afterCommit.get().name() + ")");
        }
        afterCommit = Optional.of(hook);
        return this;
    }

    @Override
    public GraphBuilder<E, S, T> endTransition() {
        requireOpen();
        closed = true;
        graph.close(this);
        return graph;
    }

    private Subject where() {
        return Subject.ofEdge(from, transition, to);
    }

    /**
     * A closed draft has already become its edge, and a built graph reads nothing more: a late call is refused. The
     * edge is named only for a refusal.
     */
    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("endTransition() was already called on " + where() + " in "
                    + Subject.graphOf(graph.key()));
        }
        if (graph.built()) {
            graph.requireUnbuilt(where());
        }
    }

    /** Records SG507 for a draft never closed: only {@code endTransition()} turns a draft into an edge. */
    void checkClosed(Problems problems) {
        if (!closed) {
            problems.add(DiagnosticCode.SG507, from.ordinal(), transition.ordinal(),
                    where() + " was never closed with endTransition()");
        }
    }

    /**
     * Turns the draft into an edge, or records the problems and returns empty. No {@link RecoveryRule} and no
     * {@link TransitionSpec} is constructed until every check has passed, so neither constructor ever refuses it.
     */
    Optional<TransitionSpec<E, S, T>> toSpec(Problems problems) {
        Subject edge = where();
        int fromIndex = from.ordinal();
        int idIndex = transition.ordinal();
        boolean valid = true;
        Optional<ActionRef<E, S, T>> actionRef = Optional.empty();
        if (actions > 1) {
            // Names are resolved for a single action only: with more, the edge is refused whatever they are called.
            problems.add(DiagnosticCode.SG507, fromIndex, idIndex, syncAction.isPresent() && asyncAction.isPresent()
                    ? edge + " declares both a synchronous and an asynchronous action"
                    : edge + " declares " + actions + " actions, but an edge runs at most one");
            valid = false;
        } else if (syncAction.isPresent() || asyncAction.isPresent()) {
            actionRef = actionRef(edge, fromIndex, idIndex, problems);
            valid = actionRef.isPresent();
        } else {
            valid = checkWithoutAction(edge, fromIndex, idIndex, problems);
        }
        if (!checkTimeoutAndOnFailure(edge, fromIndex, idIndex, problems)) {
            valid = false;
        }
        List<GuardRef<E, S, T>> guardRefs = new ArrayList<>();
        if (!collectGuards(edge, fromIndex, idIndex, problems, guardRefs)) {
            valid = false;
        }
        if (!checkFailsOn(edge, fromIndex, idIndex, problems)) {
            valid = false;
        }
        if (!checkRecoveries(edge, fromIndex, idIndex, problems)) {
            valid = false;
        }
        if (!valid) {
            return Optional.empty();
        }
        List<RecoveryRule<T>> rules = recoveryRules();
        return Optional.of(new TransitionSpec<>(from, transition, to, actionRef, guardRefs, onFailure, failsOn, timeout,
                afterCommit, rules, automatics > 0, onFailureContinues, gates > 0, externals > 0));
    }

    /** Records SG302 for each forbidden throwable type in failsOn, and answers whether it recorded none. */
    private boolean checkFailsOn(Subject edge, int fromIndex, int idIndex, Problems problems) {
        boolean valid = true;
        for (Class<? extends Throwable> type : failsOn) {
            if (FailureTypes.isForbiddenThrowable(type)) {
                problems.add(DiagnosticCode.SG302,
                        fromIndex, idIndex, edge + ": "
                        + FailureTypes.describeForbiddenFailsOn(type.getSimpleName()));
                valid = false;
            }
        }
        return valid;
    }

    /** SG302 for each type of {@code propagates}, the guard {@code guard}'s, that failsOn may not list either. */
    private static boolean checkPropagates(Subject edge, int fromIndex, int idIndex, Problems problems,
                                           GuardName guard, List<Class<? extends Throwable>> propagates) {
        boolean valid = true;
        for (Class<? extends Throwable> type : propagates) {
            if (FailureTypes.isForbiddenThrowable(type)) {
                problems.add(DiagnosticCode.SG302, fromIndex, idIndex, edge + ": "
                        + FailureTypes.describeForbiddenPropagation(guard, type.getSimpleName()));
                valid = false;
            }
        }
        return valid;
    }

    /** The declared recovery rules, in declaration order, built once every check of the edge has passed. */
    private List<RecoveryRule<T>> recoveryRules() {
        List<RecoveryRule<T>> rules = new ArrayList<>();
        for (DeclaredRecovery<T> recovery : recoveries) {
            rules.add(new RecoveryRule<>(recovery.kind(), recovery.transition(), recovery.failsOn(),
                    recovery.continueChain()));
        }
        return rules;
    }

    /**
     * The single action declared, under the name it resolves to, or empty once {@link Names#resolve} recorded why it
     * has none.
     */
    private Optional<ActionRef<E, S, T>> actionRef(Subject edge, int fromIndex, int idIndex, Problems problems) {
        Object instance = syncAction.isPresent() ? syncAction.get() : asyncAction.orElseThrow();
        Optional<ActionName> name = Names.resolve(declaredActionName, instance, ActionName::new, Names.Callback.ACTION,
                edge, fromIndex, idIndex, problems);
        if (name.isEmpty()) {
            return Optional.empty();
        } else if (syncAction.isPresent()) {
            return Optional.of(new ActionRef.Sync<>(name.get(), syncAction.get()));
        } else {
            return Optional.of(new ActionRef.Async<>(name.get(), asyncAction.orElseThrow()));
        }
    }

    /**
     * Records SG507 for each part an edge without an action cannot declare, onFailure or failsOn, recover and a
     * timeout, and answers whether it recorded nothing.
     */
    private boolean checkWithoutAction(Subject edge, int fromIndex, int idIndex, Problems problems) {
        boolean valid = true;
        if (onFailure.isPresent() || !failsOn.isEmpty()) {
            problems.add(DiagnosticCode.SG507,
                    fromIndex, idIndex, edge + " declares onFailure or failsOn without an action");
            valid = false;
        }
        if (!recoveries.isEmpty()) {
            problems.add(DiagnosticCode.SG507, fromIndex, idIndex,
                    DiagnosticMessages.describeRecoveryWithoutAction(StateName.of(from),
                            TransitionName.of(transition), StateName.of(to)));
            valid = false;
        }
        if (timeout.isPresent()) {
            problems.add(DiagnosticCode.SG507,
                    fromIndex, idIndex, edge + " declares a timeout without an asynchronous action");
            valid = false;
        }
        return valid;
    }

    /**
     * Records SG507 for a timeout on a synchronous action and for more than one onFailure, timeout or automatic
     * mark, then SG511 for a timeout that is not positive, and answers whether it recorded nothing.
     */
    private boolean checkTimeoutAndOnFailure(Subject edge, int fromIndex, int idIndex, Problems problems) {
        boolean valid = true;
        if (timeout.isPresent() && syncAction.isPresent()) {
            problems.add(DiagnosticCode.SG507,
                    fromIndex, idIndex, edge + " declares a timeout on a synchronous action");
            valid = false;
        }
        valid &= checkSingle(edge, fromIndex, idIndex, problems, Single.ON_FAILURE, onFailures);
        valid &= checkSingle(edge, fromIndex, idIndex, problems, Single.TIMEOUT, timeouts);
        valid &= checkSingle(edge, fromIndex, idIndex, problems, Single.AUTOMATIC, automatics);
        valid &= checkSingle(edge, fromIndex, idIndex, problems, Single.GATE, gates);
        valid &= checkSingle(edge, fromIndex, idIndex, problems, Single.EXTERNAL, externals);
        if (timeout.isPresent() && (timeout.get().isZero() || timeout.get().isNegative())) {
            problems.add(DiagnosticCode.SG511, fromIndex, idIndex,
                    edge + " declares a timeout that is not positive");
            valid = false;
        }
        return valid;
    }

    /** Records SG507 when the edge declares {@code single} more than once, and answers whether it did not. */
    private static boolean checkSingle(Subject edge, int fromIndex, int idIndex, Problems problems, Single single,
                                       int declared) {
        if (declared > 1) {
            problems.add(DiagnosticCode.SG507, fromIndex, idIndex, edge + " declares " + declared + " "
                    + single.description + ", but an edge has at most one");
        }
        return declared <= 1;
    }

    /**
     * Adds to {@code guardRefs}, in declaration order, each guard under the name it resolves to, and answers whether
     * every guard got one: SG105 for a guard declared twice and for two guards with one name, and what
     * {@link Names#resolve} records for a guard it cannot name.
     */
    private boolean collectGuards(Subject edge, int fromIndex, int idIndex, Problems problems,
                                  List<GuardRef<E, S, T>> guardRefs) {
        if (guards.isEmpty()) {
            return true;
        }
        boolean valid = true;
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>(guards.size()));
        // A rejection names the guard that rejected, so the name of each guard of the edge must be its own.
        Set<GuardName> named = new HashSet<>();
        for (GuardDraft<E, S, T> guard : guards) {
            if (!seen.add(guard.instance())) {
                problems.add(DiagnosticCode.SG105, fromIndex, idIndex, edge + " declares the same guard twice");
                valid = false;
                continue;
            }
            Optional<GuardName> name = Names.resolve(guard.declaredName(), guard.instance(), GuardName::new,
                    Names.Callback.GUARD, edge, fromIndex, idIndex, problems);
            if (name.isEmpty()) {
                valid = false;
                continue;
            }
            if (!named.add(name.get())) {
                problems.add(DiagnosticCode.SG105,
                        fromIndex, idIndex, edge + " declares two guards named " + name.get());
                valid = false;
                continue;
            }
            if (!checkPropagates(edge, fromIndex, idIndex, problems, name.get(), guard.propagates())) {
                valid = false;
                continue;
            }
            guardRefs.add(guard.toRef(name.get()));
        }
        return valid;
    }

    /**
     * Records, at this edge's position, what makes the declared rules invalid, and answers whether it recorded
     * nothing: SG303 once for each class that is not a failure kind, SG302 for each forbidden throwable type, and
     * SG304 once for each kind two rules declare and once for each throwable type declared twice across the rules and
     * failsOn. A type that only failsOn repeats is no problem.
     */
    private boolean checkRecoveries(Subject edge, int fromIndex, int idIndex, Problems problems) {
        if (recoveries.isEmpty()) {
            return true;
        }
        boolean valid = true;
        Set<Class<?>> kinds = new HashSet<>();
        Set<Class<?>> repeatedKinds = new HashSet<>();
        Set<Class<?>> failsOnTypes = new HashSet<>(failsOn);
        Set<Class<?>> declared = new HashSet<>();
        Set<Class<?>> repeatedTypes = new HashSet<>();
        for (DeclaredRecovery<T> recovery : recoveries) {
            Class<? extends FailureKind> kind = recovery.kind();
            if (kinds.add(kind)) {
                if (!FailureTypes.isValidKind(kind)) {
                    problems.add(DiagnosticCode.SG303,
                            fromIndex, idIndex, edge + ": " + FailureTypes.invalidKindMessage(kind));
                    valid = false;
                }
            } else if (repeatedKinds.add(kind)) {
                problems.add(DiagnosticCode.SG304, fromIndex, idIndex,
                        edge + ": " + FailureTypes.describeRepeatedKind(FailureKindName.of(kind)));
                valid = false;
            }
            for (Class<? extends Throwable> type : recovery.failsOn()) {
                if (FailureTypes.isForbiddenThrowable(type)) {
                    problems.add(DiagnosticCode.SG302, fromIndex, idIndex, edge + ": "
                            + FailureTypes.describeForbiddenRecovery(FailureKindName.of(kind),
                                    TransitionName.of(recovery.transition()), ThrowableName.of(type)));
                    valid = false;
                }
                if ((!declared.add(type) || failsOnTypes.contains(type)) && repeatedTypes.add(type)) {
                    problems.add(DiagnosticCode.SG304, fromIndex, idIndex, edge + ": "
                            + FailureTypes.describeRepeatedThrowable(ThrowableName.of(type)));
                    valid = false;
                }
            }
        }
        return valid;
    }
}
