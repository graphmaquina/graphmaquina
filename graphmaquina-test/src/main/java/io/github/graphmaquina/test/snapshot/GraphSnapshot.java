package io.github.graphmaquina.test.snapshot;

import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardRef;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.RecoveryRule;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StatePolicy;
import io.github.graphmaquina.api.SubmachineSpec;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.api.WatchRule;
import io.github.graphmaquina.api.WatchSpec;
import io.github.graphmaquina.test.internal.Argument;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import lombok.Getter;

/**
 * The structure of a graph as a flat, versioned map of path to value: the machine identity, whether any edge
 * is asynchronous, the states and their order, the catalogue of transition identifiers, the initial and
 * terminal states, every declared edge under {@code /transitions/<from>/<id>} with its destination, kind,
 * action, guards, fallback recovery identifier, the exception types its failsOn lists, recovery rules, timeout
 * and hook, the rejection policy of every state, the watches with their peers and rules, and the sub-machines
 * with their child machines and exits. It carries what a diagram leaves out, so two definitions that render
 * identically still differ here, and it carries names, types and declared values such as timeouts,
 * never lambdas or the identity of a callback, so a snapshot is stable across runs.
 *
 * <p>Absence is not recorded: a pair of an origin and an identifier with no edge has no path at all. What the
 * state would answer such a request with lives in its policy instead: {@code /policies/<state>/otherwise} and
 * {@code /policies/<state>/rejects/<id>} hold the name of the declared constant, so new words for a reason change no
 * snapshot, and {@code otherwise} holds the library's text for a terminal state that declares no policy.
 *
 * <p>The recovery rules of an edge live under {@code /transitions/<from>/<id>/recoveries}: their {@code count},
 * then for the rule at index {@code <i>} its failure kind at {@code <i>/kind}, its recovery identifier at
 * {@code <i>/transition}, and its throwable types at {@code <i>/failsOn/count} and {@code <i>/failsOn/<j>}. Kinds
 * and types are binary names, as {@link Class#getName()} gives them. An edge without rules has no
 * {@code recoveries} path at all, not even a count of zero. The indexes follow the order the rules were declared
 * in, although that order selects nothing: a returned failure is routed by its kind and a thrown one by the most
 * specific declared type. Two definitions that only reorder the rules of an edge therefore route every failure
 * alike and still differ here, at the index paths.
 *
 * <p>Whether an edge is automatic, a gate or external, and whether a route continues the chain of automatic attempts,
 * is recorded only when it is: {@code /transitions/<from>/<id>/automatic}, {@code /transitions/<from>/<id>/gate},
 * {@code /transitions/<from>/<id>/external}, {@code /transitions/<from>/<id>/onFailureContinues} and
 * {@code /transitions/<from>/<id>/recoveries/<i>/continues} hold {@code true} and are absent otherwise, so a graph that
 * declares none of them captures what it always did. A state with two or more automatic edges also records the order
 * an advance tries them in, at {@code /automaticOrder/<state>/count} and {@code /automaticOrder/<state>/<i>}, the
 * identifier at position {@code <i>}; the order is a different graph when it changes, whatever the declaration order of
 * the edges.
 * A graph whose machine takes its automatic edges on its own only on an advance also records
 * {@code /automaticChain} as {@code ON_ADVANCE}; the path is absent for the default, {@code AFTER_COMMIT}.
 *
 * <p>The sub-machine bound to a state lives under {@code /submachines/<state>}: its child machine at
 * {@code child/entity}, {@code child/states} and {@code child/transitions}, as a watch records its peer, and at
 * {@code exits/<terminal>} the identifier that each terminal state of the child exits through. A state without one
 * has no path, and neither lookup of the binding is ever invoked. The child's own graph is not recorded, so two
 * parents over children of the same key whose graphs differ capture the same snapshot; capture the child's
 * definition on its own to pin it.
 *
 * <p>The map is immutable and always in canonical order — ascending {@link String#compareTo} of the path —
 * which is also the order {@link #serialize()} writes and the order a parsed snapshot comes back in.
 */
@Getter
public final class GraphSnapshot {

    private final Map<SnapshotPath, String> fieldTexts;

    /** {@code fieldTexts} becomes the snapshot's own: every caller hands over a map that nothing else keeps. */
    private GraphSnapshot(TreeMap<SnapshotPath, String> fieldTexts) {
        this.fieldTexts = Collections.unmodifiableMap(fieldTexts);
    }

    /** Reads the definition's own accessors only: no callback of the graph is ever invoked. */
    public static GraphSnapshot capture(GraphDefinition<?, ?, ?> definition) {
        return captureTyped(Argument.DEFINITION.require(definition));
    }

    /**
     * Reads back a serialized snapshot.
     *
     * @throws IllegalArgumentException if the text is not a well-formed snapshot of the current version
     */
    public static GraphSnapshot parse(String text) {
        return new GraphSnapshot(new TreeMap<>(SnapshotCodec.parseFieldTexts(Argument.TEXT.require(text))));
    }

    public String serialize() {
        return SnapshotCodec.renderDocument(fieldTexts);
    }

    private static <E, S extends Enum<S>, T extends Enum<T>> GraphSnapshot captureTyped(
            GraphDefinition<E, S, T> definition) {
        TreeMap<SnapshotPath, String> fieldTexts = new TreeMap<>();
        putKey(fieldTexts, SnapshotPath.root(Segment.MACHINE), definition.key());
        fieldTexts.put(SnapshotPath.root(Segment.INITIAL), definition.initial().name());
        fieldTexts.put(SnapshotPath.root(Segment.HAS_ASYNC), Boolean.toString(definition.hasAsync()));
        if (definition.automaticChain() == AutomaticChain.ON_ADVANCE) {
            fieldTexts.put(SnapshotPath.root(Segment.AUTOMATIC_CHAIN), AutomaticChain.ON_ADVANCE.name());
        }
        List<S> states = definition.graph().nodes();
        putCount(fieldTexts, SnapshotPath.root(Segment.STATES), states.size());
        for (int index = 0; index < states.size(); index++) {
            fieldTexts.put(SnapshotPath.root(Segment.STATES).at(index), states.get(index).name());
        }
        T[] catalog = definition.key().transitions().getEnumConstants();
        putCount(fieldTexts, SnapshotPath.root(Segment.CATALOG), catalog.length);
        for (int index = 0; index < catalog.length; index++) {
            fieldTexts.put(SnapshotPath.root(Segment.CATALOG).at(index), catalog[index].name());
        }
        for (S terminal : definition.terminals()) {
            putMark(fieldTexts, SnapshotPath.root(Segment.TERMINALS).named(terminal));
        }
        for (TransitionSpec<E, S, T> transition : definition.transitions()) {
            captureTransition(fieldTexts, transition);
        }
        for (S state : states) {
            captureAutomaticOrder(fieldTexts, definition, state);
            capturePolicy(fieldTexts, definition.policy(state));
            definition.watch(state).ifPresent(watch -> captureWatch(fieldTexts, watch));
            definition.submachine(state).ifPresent(
                    (SubmachineSpec<E, S, T, ?, ?, ?> submachine) -> captureSubmachine(fieldTexts, submachine));
        }
        return new GraphSnapshot(fieldTexts);
    }

    /** One declared edge under {@code /transitions/<from>/<id>}: its destination, kind, fallback, callbacks and marks. */
    private static <E, S extends Enum<S>, T extends Enum<T>> void captureTransition(
            Map<SnapshotPath, String> fieldTexts, TransitionSpec<E, S, T> transition) {
        SnapshotPath path = SnapshotPath.root(Segment.TRANSITIONS)
                .named(transition.from()).named(transition.transition());
        fieldTexts.put(path.child(Segment.TO), transition.to().name());
        fieldTexts.put(path.child(Segment.KIND), transition.kind().name());
        transition.onFailure().ifPresent(id -> fieldTexts.put(path.child(Segment.ON_FAILURE), id.name()));
        captureCallbacks(fieldTexts, transition, path);
        captureRecoveries(fieldTexts, transition.recoveryRules(), path);
        captureMarks(fieldTexts, transition, path);
    }

    /**
     * The action, guards and hook the runtime would run, by name and mode only, plus the failure types and the
     * timeout of the edge: nothing here is ever invoked.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> void captureCallbacks(
            Map<SnapshotPath, String> fieldTexts, TransitionSpec<E, S, T> transition, SnapshotPath path) {
        transition.action().ifPresent(action -> {
            fieldTexts.put(path.child(Segment.ACTION).child(Segment.NAME), action.name().value());
            fieldTexts.put(path.child(Segment.ACTION).child(Segment.ASYNC), Boolean.toString(action.isAsync()));
        });
        putCount(fieldTexts, path.child(Segment.GUARDS), transition.guards().size());
        for (int index = 0; index < transition.guards().size(); index++) {
            GuardRef<E, S, T> guard = transition.guards().get(index);
            fieldTexts.put(path.child(Segment.GUARDS).at(index).child(Segment.NAME), guard.name().value());
            fieldTexts.put(path.child(Segment.GUARDS).at(index).child(Segment.ASYNC),
                    Boolean.toString(guard.isAsync()));
        }
        putCount(fieldTexts, path.child(Segment.FAILS_ON), transition.failsOn().size());
        for (int index = 0; index < transition.failsOn().size(); index++) {
            fieldTexts.put(path.child(Segment.FAILS_ON).at(index), transition.failsOn().get(index).getName());
        }
        transition.timeout().ifPresent(value -> fieldTexts.put(path.child(Segment.TIMEOUT), value.toString()));
        transition.afterCommit().ifPresent(value ->
                fieldTexts.put(path.child(Segment.AFTER_COMMIT), value.name().value()));
    }

    /**
     * The marks an edge declares: {@code automatic}, {@code onFailureContinues}, {@code gate} and {@code external},
     * each written as {@code true} only when it is set, so a graph that declares none has the paths it always had.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> void captureMarks(
            Map<SnapshotPath, String> fieldTexts, TransitionSpec<E, S, T> transition, SnapshotPath path) {
        if (transition.automatic()) {
            putMark(fieldTexts, path.child(Segment.AUTOMATIC));
        }
        if (transition.onFailureContinues()) {
            putMark(fieldTexts, path.child(Segment.ON_FAILURE_CONTINUES));
        }
        if (transition.gate()) {
            putMark(fieldTexts, path.child(Segment.GATE));
        }
        if (transition.external()) {
            putMark(fieldTexts, path.child(Segment.EXTERNAL));
        }
    }

    /**
     * The order in which an advance tries the automatic edges of {@code state}, which the state declares only when
     * it has two or more: their count at {@code /automaticOrder/<state>/count} and the identifier at each index. The
     * edges are counted from {@code outgoingFrom}, and {@code automaticFrom} is asked only for a state with two or
     * more, so a graph without such a state never calls it.
     */
    private static <E, S extends Enum<S>, T extends Enum<T>> void captureAutomaticOrder(
            Map<SnapshotPath, String> fieldTexts, GraphDefinition<E, S, T> definition, S state) {
        long marked = definition.outgoingFrom(state).stream().filter(TransitionSpec::automatic).count();
        if (marked < 2) {
            return;
        }
        List<TransitionSpec<E, S, T>> automatic = definition.automaticFrom(state);
        SnapshotPath path = SnapshotPath.root(Segment.AUTOMATIC_ORDER).named(state);
        putCount(fieldTexts, path, automatic.size());
        for (int index = 0; index < automatic.size(); index++) {
            fieldTexts.put(path.at(index), automatic.get(index).transition().name());
        }
    }

    /** The recovery rules of an edge, indexed in declaration order; an edge without rules records nothing here. */
    private static <T extends Enum<T>> void captureRecoveries(
            Map<SnapshotPath, String> fieldTexts, List<RecoveryRule<T>> rules, SnapshotPath path) {
        if (rules.isEmpty()) {
            return;
        }
        putCount(fieldTexts, path.child(Segment.RECOVERIES), rules.size());
        for (int index = 0; index < rules.size(); index++) {
            RecoveryRule<T> rule = rules.get(index);
            SnapshotPath rulePath = path.child(Segment.RECOVERIES).at(index);
            fieldTexts.put(rulePath.child(Segment.KIND), rule.kind().getName());
            fieldTexts.put(rulePath.child(Segment.TRANSITION), rule.transition().name());
            if (rule.continueChain()) {
                putMark(fieldTexts, rulePath.child(Segment.CONTINUES));
            }
            putCount(fieldTexts, rulePath.child(Segment.FAILS_ON), rule.failsOn().size());
            for (int type = 0; type < rule.failsOn().size(); type++) {
                fieldTexts.put(rulePath.child(Segment.FAILS_ON).at(type), rule.failsOn().get(type).getName());
            }
        }
    }

    private static <S extends Enum<S>, T extends Enum<T>> void capturePolicy(
            Map<SnapshotPath, String> fieldTexts, StatePolicy<S, T> policy) {
        SnapshotPath path = SnapshotPath.root(Segment.POLICIES).named(policy.state());
        fieldTexts.put(path.child(Segment.OTHERWISE), recorded(policy.otherwise()));
        for (Map.Entry<T, RejectionReason> rejection : policy.rejectionReasons().entrySet()) {
            fieldTexts.put(path.child(Segment.REJECTS).named(rejection.getKey()), recorded(rejection.getValue()));
        }
    }

    /** The name of a constant, whatever its {@code toString()} says, or the text of a reason the library words. */
    private static String recorded(RejectionReason reason) {
        return reason instanceof Enum<?> constant ? constant.name() : reason.text();
    }

    /** The child machine of a sub-machine, by its key's three types, and the exit of each terminal state. */
    private static <E, S extends Enum<S>, T extends Enum<T>, P, Q extends Enum<Q>, U extends Enum<U>>
            void captureSubmachine(Map<SnapshotPath, String> fieldTexts, SubmachineSpec<E, S, T, P, Q, U> submachine) {
        SnapshotPath path = SnapshotPath.root(Segment.SUBMACHINES).named(submachine.state());
        putKey(fieldTexts, path.child(Segment.CHILD), submachine.childKey());
        for (Map.Entry<Q, T> exit : submachine.exits().entrySet()) {
            fieldTexts.put(path.child(Segment.EXITS).named(exit.getKey()), exit.getValue().name());
        }
    }

    private static <E, S extends Enum<S>, T extends Enum<T>> void captureWatch(
            Map<SnapshotPath, String> fieldTexts, WatchSpec<E, S, T, ?, ?, ?> watch) {
        SnapshotPath path = SnapshotPath.root(Segment.WATCHES).named(watch.state());
        putKey(fieldTexts, path.child(Segment.PEER), watch.peer());
        putCount(fieldTexts, path.child(Segment.RULES), watch.rules().size());
        for (int index = 0; index < watch.rules().size(); index++) {
            WatchRule<E, S, T, ?, ?, ?> rule = watch.rules().get(index);
            fieldTexts.put(path.child(Segment.RULES).at(index).child(Segment.CONDITION),
                    rule.condition().name().value());
            fieldTexts.put(path.child(Segment.RULES).at(index).child(Segment.TRANSITION), rule.transition().name());
        }
    }

    /** How many elements the list at {@code path} holds. */
    private static void putCount(Map<SnapshotPath, String> fieldTexts, SnapshotPath path, int count) {
        fieldTexts.put(path.child(Segment.COUNT), Integer.toString(count));
    }

    /** The three classes of a machine's key, under {@code path}. */
    private static void putKey(Map<SnapshotPath, String> fieldTexts, SnapshotPath path, MachineKey<?, ?, ?> key) {
        fieldTexts.put(path.child(Segment.ENTITY), key.entity().getName());
        fieldTexts.put(path.child(Segment.STATES), key.states().getName());
        fieldTexts.put(path.child(Segment.TRANSITIONS), key.transitions().getName());
    }

    /** Records something that is only written when it holds, as a terminal state or a mark of an edge is. */
    private static void putMark(Map<SnapshotPath, String> fieldTexts, SnapshotPath path) {
        fieldTexts.put(path, "true");
    }
}
