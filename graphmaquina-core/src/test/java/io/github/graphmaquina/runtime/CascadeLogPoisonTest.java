package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.SharedReasons.BLOCKED;
import static io.github.graphmaquina.runtime.Role.CHILD;
import static io.github.graphmaquina.runtime.Role.FIRST;
import static io.github.graphmaquina.runtime.Role.GRANDCHILD;
import static io.github.graphmaquina.runtime.Role.LAST;
import static io.github.graphmaquina.runtime.Role.REFUSED;
import static io.github.graphmaquina.runtime.Role.ROOT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.CascadePolicy;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.StatesWritten;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.error.CallFailedException;
import io.github.graphmaquina.error.CascadeCycleException;
import io.github.graphmaquina.error.CascadeDepthExceededException;
import io.github.graphmaquina.fixtures.LibraryLog;
import io.github.graphmaquina.fixtures.LogMark;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** A fatal TRACE backend cannot make a failed cascade safe to commit when the action catches that Error. */
class CascadeLogPoisonTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        STATE_A_POLICY("GO leaves A");

        private final String text;
    }

    /** The states of a node. */
    enum State { A, B }

    /** The one request. */
    enum Step { GO }

    /** A node with children to cascade to and an optional refusal expressed by {@code blocked}. */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    static final class Node {
        @NonNull
        private final String name;
        private final boolean blocked;
        @NonNull
        private final List<Node> children;
        private State state = State.A;
    }

    /** An entity whose machine is absent from the registry. */
    static final class Missing { }

    /** A handler that throws the supplied Error at each line its target selects. */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    static final class BreakingHandler extends Handler {
        @NonNull
        private final Predicate<LogRecord> target;
        @NonNull
        private final AssertionError fatal;

        @Override public void publish(LogRecord record) {
            if (target.test(record)) {
                throw fatal;
            }
        }

        @Override public void flush() { }
        @Override public void close() { }
    }

    private static final ActionName CASCADE_ACTION = new ActionName("cascade");

    /** What a poison line writes before its error. */
    private static final String POISON_ERROR = LogMark.POISON.text() + LogMark.ERROR.text();

    /** What the Error of the TRACE backend says. */
    private static final String BACKEND_BROKEN = "the TRACE backend failed";

    /** A cascade of the root one of whose log lines breaks: the rollback of its collected elements, or its poison. */
    private enum BrokenCascade { COLLECT_ROLLBACK, AGGREGATE, CYCLE, UNKNOWN, EMPTY_UNKNOWN }

    private static GraphDefinition<Node, State, Step> graphWhoseRootCatchesTheCascadeError(BrokenCascade scenario,
            MachineKey<Node, State, Step> key, MachineKey<Missing, State, Step> missing, Node root,
            List<Error> caught) {
        return StateGraph.define(key).initial(State.A).terminal(State.B)
                .statePolicy(State.A, Reason.STATE_A_POLICY)
                .transition(Step.GO, State.A, State.B)
                .guard(new GuardName("allowed"), (GuardContext<Node, State, Step> ctx) -> ctx.entity().blocked
                        ? GuardResult.reject(BLOCKED) : GuardResult.pass())
                .action(CASCADE_ACTION, (TransitionContext<Node, State, Step> ctx) -> {
                    if (ctx.entity() == root) {
                        try {
                            cascadeAsTheScenarioSays(scenario, ctx, key, missing, root);
                        } catch (Error thrown) {
                            caught.add(thrown);
                        }
                    }
                    return ActionOutcome.ok();
                }).endTransition().build();
    }

    private static void cascadeAsTheScenarioSays(BrokenCascade scenario, TransitionContext<Node, State, Step> ctx,
            MachineKey<Node, State, Step> key, MachineKey<Missing, State, Step> missing, Node root) {
        switch (scenario) {
            case CYCLE -> ctx.cascade(key, root, Step.GO);
            case UNKNOWN -> ctx.cascade(missing, new Missing(), Step.GO);
            case EMPTY_UNKNOWN -> ctx.cascadeAll(missing, List.of(), Step.GO, CascadePolicy.COLLECT);
            default -> ctx.cascadeAll(key, root.children, Step.GO, CascadePolicy.COLLECT);
        }
    }

    private static boolean isThePoisonOfTheRoot(LogRecord record) {
        return record.getMessage().contains(" depth=0" + POISON_ERROR);
    }

    @ParameterizedTest
    @EnumSource
    void catchingAnErrorOfTheCascadeLogStillPreventsCommit(BrokenCascade scenario) {
        MachineKey<Node, State, Step> key = MachineKey.of(Node.class, State.class, Step.class);
        MachineKey<Missing, State, Step> missing = MachineKey.of(Missing.class, State.class, Step.class);
        Node first = new Node(FIRST.id(), false, List.of());
        Node refused = new Node(REFUSED.id(), true, List.of());
        Node last = new Node(LAST.id(), false, List.of());
        Node root = new Node(ROOT.id(), false, List.of(first, refused, last));
        AssertionError fatal = new AssertionError(BACKEND_BROKEN);
        List<Error> caught = new ArrayList<>();
        GraphDefinition<Node, State, Step> graph = graphWhoseRootCatchesTheCascadeError(scenario, key, missing, root,
                caught);
        Predicate<LogRecord> line = scenario == BrokenCascade.COLLECT_ROLLBACK
                ? LogMark.COLLECT_ROLLBACK::isIn : CascadeLogPoisonTest::isThePoisonOfTheRoot;
        BreakingHandler handler = new BreakingHandler(line, fatal);
        Logger logger = Logger.getLogger(CallLog.class.getPackageName());
        try (LibraryLog log = LibraryLog.runtime(Level.FINER)) {
            logger.addHandler(handler);
            try {
                StateMachine<Node, State, Step> machine = StateMachines.from(graph)
                        .state((Node node) -> node.state, (Node node, State state) -> node.state = state)
                        .identity((Node node) -> node.name).recordTrail().build();
                CallFailedException failure = assertThrows(CallFailedException.class,
                        () -> machine.execute(root, Step.GO));
                assertEquals(StatesWritten.NONE, failure.statesWritten());
                assertEquals(List.of(State.A, State.A, State.A, State.A),
                        List.of(root.state, first.state, refused.state, last.state));
                assertEquals(1, caught.size());
                assertSame(fatal, caught.getFirst());
                assertTrue(log.records().stream().anyMatch(line));
            } finally {
                logger.removeHandler(handler);
            }
        }
    }

    /** The abort a collected element ends in, and the log line that breaks: its rollback, or its poison. */
    private enum CollectedAbort { CYCLE, DEPTH, CYCLE_POISON, DEPTH_POISON }

    private static boolean cyclic(CollectedAbort scenario) {
        return scenario == CollectedAbort.CYCLE || scenario == CollectedAbort.CYCLE_POISON;
    }

    private static GraphDefinition<Node, State, Step> graphWhoseRootCollectsItsElements(CollectedAbort scenario,
            MachineKey<Node, State, Step> key, Node root, List<Error> caught) {
        return StateGraph.define(key).initial(State.A).terminal(State.B)
                .statePolicy(State.A, Reason.STATE_A_POLICY)
                .transition(Step.GO, State.A, State.B)
                .action(CASCADE_ACTION, (TransitionContext<Node, State, Step> ctx) -> {
                    Node node = ctx.entity();
                    List<Node> elements = cyclic(scenario) && node == root ? List.of(root) : node.children;
                    if (!elements.isEmpty()) {
                        try {
                            ctx.cascadeAll(key, elements, Step.GO, CascadePolicy.COLLECT);
                        } catch (Error thrown) {
                            caught.add(thrown);
                        }
                    }
                    return ActionOutcome.ok();
                }).endTransition().build();
    }

    /** Selects the poison lines whose error is of the class {@code error}. */
    private static Predicate<LogRecord> poisonOf(Class<? extends Exception> error) {
        return (LogRecord record) ->
                record.getMessage().contains(POISON_ERROR + error.getName());
    }

    private static Predicate<LogRecord> lineToBreakFor(CollectedAbort scenario) {
        return switch (scenario) {
            case CYCLE, DEPTH -> LogMark.COLLECT_ROLLBACK::isIn;
            case CYCLE_POISON -> poisonOf(CascadeCycleException.class);
            case DEPTH_POISON -> poisonOf(CascadeDepthExceededException.class);
        };
    }

    /**
     * A COLLECT element that ends in an abort the cascade throws without poisoning, a cycle or the depth limit, poisons
     * the call, which stays poisoned while the element is rolled back and logged: an Error of its poison line or of its
     * collect-rollback line, which the action catches, still aborts the call.
     */
    @ParameterizedTest
    @EnumSource
    void anUnpoisonedCollectAbortStaysPoisonedThroughItsRollbackLine(CollectedAbort scenario) {
        MachineKey<Node, State, Step> key = MachineKey.of(Node.class, State.class, Step.class);
        Node grandchild = new Node(GRANDCHILD.id(), false, List.of());
        Node child = new Node(CHILD.id(), false, List.of(grandchild));
        Node root = new Node(ROOT.id(), false, List.of(child));
        AssertionError fatal = new AssertionError(BACKEND_BROKEN);
        List<Error> caught = new ArrayList<>();
        GraphDefinition<Node, State, Step> graph = graphWhoseRootCollectsItsElements(scenario, key, root, caught);
        Predicate<LogRecord> line = lineToBreakFor(scenario);
        BreakingHandler handler = new BreakingHandler(line, fatal);
        Logger logger = Logger.getLogger(CallLog.class.getPackageName());
        try (LibraryLog log = LibraryLog.runtime(Level.FINER)) {
            logger.addHandler(handler);
            try (MachineRegistry registry = MachineRegistry.builder().maxCascadeDepth(1)
                    .add(StateMachines.from(graph)
                            .state((Node node) -> node.state, (Node node, State state) -> node.state = state)
                            .identity((Node node) -> node.name))
                    .build()) {
                CallFailedException failure = assertThrows(CallFailedException.class,
                        () -> registry.of(key).execute(root, Step.GO));
                assertEquals(StatesWritten.NONE, failure.statesWritten());
                assertEquals(List.of(State.A, State.A, State.A),
                        List.of(root.state, child.state, grandchild.state));
                assertEquals(scenario == CollectedAbort.DEPTH ? 2 : 1, caught.size());
                for (Error thrown : caught) {
                    assertSame(fatal, thrown);
                }
                assertTrue(log.records().stream().anyMatch(line));
            } finally {
                logger.removeHandler(handler);
            }
        }
    }
}
