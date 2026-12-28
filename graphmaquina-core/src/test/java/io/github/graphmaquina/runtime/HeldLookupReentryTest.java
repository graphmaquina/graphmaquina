package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.DocParts.CASCADES_ACTION;
import static io.github.graphmaquina.fixtures.SharedReasons.PARENT_ONLY_COMPLETES;
import static io.github.graphmaquina.runtime.Role.PARENT;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CascadePolicy;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.api.OutcomeStatus;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.api.TransitionGuard;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.error.CallFailedException;
import io.github.graphmaquina.fixtures.CallbackNames;
import io.github.graphmaquina.name.ActionName;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * A nested check asks whether the call holds its entity while that entity's identity, compared with an entry of the
 * log, cascades the entity itself through the root action's retained context: the entry that cascade adds is compared
 * too, so the check is refused as held, whether the log is short or long.
 */
class HeldLookupReentryTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        NODE_ONLY_GOES("a node only goes");

        private final String text;
    }

    /** States of a node. */
    enum Status { A, B }

    /** The one identifier of a node. */
    enum Step { GO }

    /** States of the parent. */
    enum ParentStatus { OPEN, DONE }

    /** The one identifier of the parent. */
    enum ParentStep { COMPLETE }

    /** An identity that, compared once with {@code trigger}, first runs {@code onCompare}. */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    static final class Key {
        private final int value;
        private Optional<Key> trigger = Optional.empty();
        private Optional<Runnable> onCompare = Optional.empty();

        @Override
        public boolean equals(Object other) {
            if (onCompare.isPresent() && trigger.isPresent() && other == trigger.get()) {
                Runnable compare = onCompare.get();
                onCompare = Optional.empty();
                compare.run();
            }
            return other instanceof Key that && that.value == value;
        }

        @Override
        public int hashCode() {
            return value;
        }
    }

    /** A node with its identity. */
    static final class Node {
        final Key id;
        Status status = Status.A;

        Node(int value) {
            id = new Key(value);
        }
    }

    /** The parent, whose COMPLETE cascades GO to its nodes, then to {@code guarded}. */
    static final class Parent {
        final List<Node> nodes = new ArrayList<>();
        ParentStatus status = ParentStatus.OPEN;
    }

    static final MachineKey<Node, Status, Step> NODES = MachineKey.of(Node.class, Status.class, Step.class);
    static final MachineKey<Parent, ParentStatus, ParentStep> PARENTS =
            MachineKey.of(Parent.class, ParentStatus.class, ParentStep.class);
    /** What the rolled-back scenario records, as measured on the release before the held index. */
    private static final List<String> EXPECTED_ROLLED_BACK = List.of("z checks y: ELIGIBLE",
            "cascade threw CascadeException", "guarded checks x: ELIGIBLE", "call threw CascadeException", "x=A");

    @Test
    void anEntityThatItsIdentityCascadesDuringAShortLookupIsHeld() {
        assertEquals(List.of(CheckAnswer.HELD, Status.B, OutcomeStatus.APPLIED), run(4));
    }

    @Test
    void anEntityThatItsIdentityCascadesDuringALongLookupIsHeld() {
        assertEquals(List.of(CheckAnswer.HELD, Status.B, OutcomeStatus.APPLIED), run(40));
    }

    /**
     * The cascade that the identity starts fails once a step it cascades to has run a held lookup of its own over the
     * longer log: the failure rolls back what the identity's cascade added, the identity carries on, and the lookup
     * that called it compares the entries that remain.
     */
    @Test
    void aLookupGoesOnOverTheLogThatAFailedCascadeOfItsIdentityLeft() {
        assertEquals(EXPECTED_ROLLED_BACK, runRolledBack(40));
    }

    /** The edge GO of the nodes, from A to B, with the guard {@code checks}. */
    private static TransitionBuilder<Node, Status, Step> going(TransitionGuard<Node, Status, Step> checks) {
        return StateGraph.define(NODES).initial(Status.A)
                .terminal(Status.B).statePolicy(Status.A, Reason.NODE_ONLY_GOES)
                .transition(Step.GO, Status.A, Status.B)
                .guard(CallbackNames.CHECKS, checks);
    }

    /** A guard that passes, and that adds to {@code seen} what {@code guarded}'s check of {@code x} answers. */
    private static TransitionGuard<Node, Status, Step> asking(Node guarded, Node x,
            AtomicReference<StateMachine<Node, Status, Step>> nodes, List<? super CheckAnswer> seen) {
        return (GuardContext<Node, Status, Step> ctx) -> {
            if (ctx.entity() == guarded) {
                seen.add(CheckAnswer.of(nodes.get(), x, Step.GO));
            }
            return GuardResult.pass();
        };
    }

    /**
     * The call of a parent of {@code size} nodes: its action keeps its context, cascades GO to each node, then to the
     * guarded node, whose guard checks the node {@code x}; {@code x}'s identity, compared with the fifth node's,
     * cascades {@code x} through the kept context. What the check answered, {@code x}'s state, the outcome's status.
     */
    private static List<Object> run(int size) {
        Parent parent = new Parent();
        for (int value = 0; value < size; value++) {
            parent.nodes.add(new Node(value));
        }
        Node guarded = new Node(1000);
        Node x = new Node(2000);
        List<Object> seen = new ArrayList<>();
        AtomicReference<TransitionContext<Parent, ParentStatus, ParentStep>> kept = new AtomicReference<>();
        AtomicReference<StateMachine<Node, Status, Step>> nodes = new AtomicReference<>();
        x.id.trigger = Optional.of(parent.nodes.get(3).id);
        x.id.onCompare = Optional.of(() -> kept.get().cascade(NODES, x, Step.GO));
        GraphDefinition<Node, Status, Step> nodeGraph = going(asking(guarded, x, nodes, seen))
                .endTransition().build();
        try (MachineRegistry registry = registry(nodeGraph, guarded, kept)) {
            nodes.set(registry.of(NODES));
            Outcome<Parent, ParentStatus, ParentStep> outcome = registry.of(PARENTS).execute(parent,
                    ParentStep.COMPLETE);
            seen.add(x.status);
            seen.add(outcome.status());
        }
        return seen;
    }

    /**
     * The call of a parent of {@code size} nodes whose action keeps its context, cascades GO to each node, then to the
     * guarded node, whose guard checks the node {@code x}. {@code x}'s identity, compared with the fourth node's,
     * cascades {@code x} through the kept context, as a COLLECT cascade, and catches what that throws; {@code x}'s action cascades the node
     * {@code z}, whose guard checks the node {@code y}, then throws. What happened, in order, then {@code x}'s state
     * and how the call ended.
     */
    private static List<String> runRolledBack(int size) {
        Parent parent = new Parent();
        for (int value = 0; value < size; value++) {
            parent.nodes.add(new Node(value));
        }
        Node guarded = new Node(1000);
        Node x = new Node(2000);
        List<String> seen = new ArrayList<>();
        AtomicReference<TransitionContext<Parent, ParentStatus, ParentStep>> kept = new AtomicReference<>();
        AtomicReference<StateMachine<Node, Status, Step>> nodes = new AtomicReference<>();
        x.id.trigger = Optional.of(parent.nodes.get(3).id);
        x.id.onCompare = Optional.of(() -> cascadeCatching(kept.get(), x, seen));
        try (MachineRegistry registry = registry(failing(guarded, x, nodes, seen), guarded, kept)) {
            nodes.set(registry.of(NODES));
            seen.add(ending(registry.of(PARENTS), parent));
            seen.add("x=" + x.status);
        }
        return seen;
    }

    /**
     * Cascades {@code x} through {@code kept}, as a COLLECT cascade of one, which rolls {@code x} back when it fails,
     * adding to {@code seen} that it did or what it threw.
     */
    private static void cascadeCatching(TransitionContext<Parent, ParentStatus, ParentStep> kept, Node x,
            List<String> seen) {
        try {
            kept.cascadeAll(NODES, List.of(x), Step.GO, CascadePolicy.COLLECT);
            seen.add("cascaded");
        } catch (RuntimeException failed) {
            seen.add("cascade threw " + failed.getClass().getSimpleName());
        }
    }

    /** How the call of {@code parent} ended: its outcome's status, or the failure it threw. */
    private static String ending(StateMachine<Parent, ParentStatus, ParentStep> parents, Parent parent) {
        try {
            return parents.execute(parent, ParentStep.COMPLETE).status().name();
        } catch (CallFailedException failed) {
            return "call threw " + failed.getClass().getSimpleName();
        }
    }

    /**
     * The node graph whose guard has {@code guarded} check {@code x}, and the node {@code z} check the node {@code y},
     * and whose action has {@code x} cascade {@code z}, then throw.
     */
    private static GraphDefinition<Node, Status, Step> failing(Node guarded, Node x,
            AtomicReference<StateMachine<Node, Status, Step>> nodes, List<String> seen) {
        Node z = new Node(3000);
        Node y = new Node(4000);
        return going((GuardContext<Node, Status, Step> ctx) -> {
                    if (ctx.entity() == guarded) {
                        seen.add("guarded checks x: " + CheckAnswer.of(nodes.get(), x, Step.GO));
                    } else if (ctx.entity() == z) {
                        seen.add("z checks y: " + CheckAnswer.of(nodes.get(), y, Step.GO));
                    }
                    return GuardResult.pass();
                })
                .action(new ActionName("acts"), (TransitionContext<Node, Status, Step> ctx) -> {
                    if (ctx.entity() == x) {
                        ctx.cascade(NODES, z, Step.GO);
                        throw new IllegalStateException("x fails");
                    }
                    return ActionOutcome.ok();
                })
                .endTransition().build();
    }

    /**
     * The identity runs its cascade as the lookup compares it with the first entry of a long log, the root's own hop:
     * the entry that adds is compared all the same, so the node it cascades is held, and only that one.
     */
    @Test
    void aCascadeAtTheFirstEntryOfALongLogIsComparedByTheRestOfTheLookup() {
        Node x = new Node(2000);
        assertEquals(CheckAnswer.HELD, runFromANode(x, x));
        assertEquals(CheckAnswer.ELIGIBLE, runFromANode(new Node(2000), new Node(5000)));
    }

    /**
     * What a guard's check of {@code x} answers in the call of a node that keeps its context and cascades GO to forty
     * nodes, then to the guarded one. {@code x}'s identity is compared with the root's twice, in flight and then as the
     * first entry of the log, and that second time cascades {@code cascaded} through the kept context.
     */
    private static CheckAnswer runFromANode(Node x, Node cascaded) {
        Node root = new Node(1);
        Node guarded = new Node(1000);
        List<CheckAnswer> seen = new ArrayList<>();
        AtomicReference<TransitionContext<Node, Status, Step>> kept = new AtomicReference<>();
        AtomicReference<StateMachine<Node, Status, Step>> nodes = new AtomicReference<>();
        x.id.trigger = Optional.of(root.id);
        x.id.onCompare = Optional.of(() ->
                x.id.onCompare = Optional.of(() -> kept.get().cascade(NODES, cascaded, Step.GO)));
        GraphDefinition<Node, Status, Step> graph = going(asking(guarded, x, nodes, seen))
                .action(CASCADES_ACTION, (TransitionContext<Node, Status, Step> ctx) -> {
                    if (ctx.entity() == root) {
                        kept.set(ctx);
                        for (int value = 100; value < 140; value++) {
                            ctx.cascade(NODES, new Node(value), Step.GO);
                        }
                        ctx.cascade(NODES, guarded, Step.GO);
                    }
                    return ActionOutcome.ok();
                })
                .endTransition().build();
        nodes.set(StateMachines.from(graph).state((Node n) -> n.status, (Node n, Status s) -> n.status = s)
                .identity((Node n) -> n.id).build());
        assertEquals(OutcomeStatus.APPLIED, nodes.get().execute(root, Step.GO).status());
        assertEquals(Status.B, cascaded.status);
        assertEquals(1, seen.size());
        return seen.get(0);
    }

    /** The registry of {@code nodeGraph} and of the parent, whose action keeps its context in {@code kept}. */
    private static MachineRegistry registry(GraphDefinition<Node, Status, Step> nodeGraph, Node guarded,
            AtomicReference<TransitionContext<Parent, ParentStatus, ParentStep>> kept) {
        GraphDefinition<Parent, ParentStatus, ParentStep> parentGraph = StateGraph.define(PARENTS)
                .initial(ParentStatus.OPEN).terminal(ParentStatus.DONE)
                .statePolicy(ParentStatus.OPEN, PARENT_ONLY_COMPLETES)
                .transition(ParentStep.COMPLETE, ParentStatus.OPEN, ParentStatus.DONE)
                .action(CASCADES_ACTION, (TransitionContext<Parent, ParentStatus, ParentStep> ctx) -> {
                    kept.set(ctx);
                    for (Node node : ctx.entity().nodes) {
                        ctx.cascade(NODES, node, Step.GO);
                    }
                    ctx.cascade(NODES, guarded, Step.GO);
                    return ActionOutcome.ok();
                })
                .endTransition().build();
        return MachineRegistry.builder()
                .add(StateMachines.from(nodeGraph).state((Node n) -> n.status, (Node n, Status s) -> n.status = s)
                        .identity((Node n) -> n.id))
                .add(StateMachines.from(parentGraph)
                        .state((Parent p) -> p.status, (Parent p, ParentStatus s) -> p.status = s)
                        .identity((Parent p) -> PARENT.id()))
                .build();
    }
}
