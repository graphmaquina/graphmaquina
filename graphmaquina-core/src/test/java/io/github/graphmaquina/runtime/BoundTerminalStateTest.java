package io.github.graphmaquina.runtime;

import static io.github.graphmaquina.fixtures.SharedTexts.ONLY_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.TransitionContext;
import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.fixtures.CallbackNames;
import io.github.graphmaquina.fixtures.HandWrittenGraph;
import io.github.graphmaquina.fixtures.Probe;
import io.github.graphmaquina.name.ActionName;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * A middle machine whose state NODE is terminal and holds an inner machine, which only a graph written by hand can
 * declare: the DSL refuses it. The outer machine holds the middle one, and NODE selects its exit. A step that leaves
 * the middle machine in NODE ends in a terminal state, so the outer machine's exit runs; when the inner machine ends
 * as it starts, NODE's own exit takes the middle machine on to a state that is not terminal, and the outer machine
 * stays where it was.
 */
class BoundTerminalStateTest {

    /** The reasons that the tests of this class give. */
    @Getter
    @RequiredArgsConstructor
    private enum Reason implements RejectionReason {
        IT_FINISHES_OR_PAUSES("it finishes or pauses"),
        IT_RETRIES_OR_FINISHES("it retries or finishes"),
        IT_ENTERS_THE_NODE("it enters the node"),
        IT_LEAVES("it leaves"),
        IT_CLOSES("it closes"),
        IT_WAITS_FOR_THE_MIDDLE_MACHINE("it waits for the middle machine");

        private final String text;
    }

    /** States of the outer machine, which holds the middle one while it is HOLDING. */
    enum OuterState { HOLDING, DONE }

    /** Identifiers of the outer machine. */
    enum OuterId { FINISH }

    /** States of the middle machine: NODE holds the inner machine and is terminal too. */
    enum MiddleState { OUTSIDE, NODE, AFTER, CLOSED }

    /** Identifiers of the middle machine; the end of the inner machine selects LEAVE. */
    enum MiddleId { ENTER, SKIP, LEAVE, CLOSE }

    /** States of the inner machine. */
    enum InnerState { RUNNING, PAUSED, DONE }

    /** Identifiers of the inner machine. */
    enum InnerId { FINISH, PAUSE, GIVE_UP, RETRY }

    /** The only state of the leaf, its initial and terminal one. */
    enum LeafState { ENDED }

    /** The leaf declares no edge. */
    enum LeafId { UNUSED }

    /** One entity with the state of each machine. */
    static final class Nest {
        private OuterState outer = OuterState.HOLDING;
        private MiddleState middle = MiddleState.OUTSIDE;
        private InnerState inner = InnerState.PAUSED;
        private LeafState leaf = LeafState.ENDED;
    }

    /** Where the outer, middle and inner machines of a nest ended. */
    private record Ends(OuterState outer, MiddleState middle, InnerState inner) { }

    private static final MachineKey<Nest, OuterState, OuterId> OUTER =
            MachineKey.of(Nest.class, OuterState.class, OuterId.class);
    private static final MachineKey<Nest, MiddleState, MiddleId> MIDDLE =
            MachineKey.of(Nest.class, MiddleState.class, MiddleId.class);
    private static final MachineKey<Nest, InnerState, InnerId> INNER =
            MachineKey.of(Nest.class, InnerState.class, InnerId.class);
    private static final MachineKey<Nest, LeafState, LeafId> LEAF =
            MachineKey.of(Nest.class, LeafState.class, LeafId.class);

    private final Probe<Nest, InnerState, InnerId> retry = new Probe<>();
    private final Probe<Nest, InnerState, InnerId> finish = new Probe<>();
    private final Probe<Nest, OuterState, OuterId> outerExit = new Probe<>();
    /** Where NODE's own exit leaves the middle machine. */
    private MiddleState left = MiddleState.AFTER;
    /** The parent the middle machine finds. */
    private Function<Nest, Optional<Nest>> parentOfMiddle = Optional::of;
    private final GraphDefinition<Nest, LeafState, LeafId> leaf =
            StateGraph.define(LEAF).initial(LeafState.ENDED).terminal(LeafState.ENDED).build();

    /** RUNNING, the initial state, finishes or pauses; when {@code leafExit} is present, it holds the leaf. */
    private GraphDefinition<Nest, InnerState, InnerId> inner(Optional<InnerId> leafExit) {
        GraphBuilder<Nest, InnerState, InnerId> graph = StateGraph.define(INNER)
                .initial(InnerState.RUNNING).terminal(InnerState.DONE).allowsCycle(InnerState.PAUSED)
                .statePolicy(InnerState.RUNNING, Reason.IT_FINISHES_OR_PAUSES)
                .statePolicy(InnerState.PAUSED, Reason.IT_RETRIES_OR_FINISHES)
                .transition(InnerId.FINISH, InnerState.RUNNING, InnerState.DONE)
                    .action(CallbackNames.FINISH, finish)
                    .onFailure(InnerId.GIVE_UP).endTransition()
                .transition(InnerId.GIVE_UP, InnerState.RUNNING, InnerState.PAUSED).endTransition()
                .transition(InnerId.PAUSE, InnerState.RUNNING, InnerState.PAUSED).endTransition()
                .transition(InnerId.RETRY, InnerState.PAUSED, InnerState.PAUSED).action(new ActionName("Retry"), retry)
                    .endTransition()
                .transition(InnerId.FINISH, InnerState.PAUSED, InnerState.DONE).endTransition();
        if (leafExit.isPresent()) {
            graph.submachine(InnerState.RUNNING, leaf).exit(LeafState.ENDED, leafExit.get()).endSubmachine();
        }
        return graph.build();
    }

    /** NODE holds {@code inner}, which finds no parent when {@code free}. */
    private GraphDefinition<Nest, MiddleState, MiddleId> middle(GraphDefinition<Nest, InnerState, InnerId> inner,
                                                                boolean free) {
        GraphBuilder<Nest, MiddleState, MiddleId> graph = StateGraph.define(MIDDLE)
                .initial(MiddleState.OUTSIDE).terminal(MiddleState.CLOSED)
                .statePolicy(MiddleState.OUTSIDE, Reason.IT_ENTERS_THE_NODE)
                .statePolicy(MiddleState.NODE, Reason.IT_LEAVES)
                .statePolicy(MiddleState.AFTER, Reason.IT_CLOSES)
                .transition(MiddleId.ENTER, MiddleState.OUTSIDE, MiddleState.NODE).endTransition()
                .transition(MiddleId.SKIP, MiddleState.OUTSIDE, MiddleState.AFTER).endTransition()
                .transition(MiddleId.LEAVE, MiddleState.NODE, left).endTransition()
                .transition(MiddleId.CLOSE, MiddleState.AFTER, MiddleState.CLOSED).endTransition()
                .submachine(MiddleState.NODE, inner, (Nest nest) -> Optional.of(nest),
                        (Nest nest) -> free ? Optional.<Nest>empty() : Optional.of(nest))
                    .exit(InnerState.DONE, MiddleId.LEAVE).endSubmachine();
        if (left == MiddleState.NODE) {
            graph.allowsCycle(MiddleState.NODE);
        }
        return new HandWrittenGraph<>(graph.build()) {
            @Override
            public Set<MiddleState> terminals() { return Set.of(MiddleState.NODE, MiddleState.CLOSED); }
        };
    }

    /**
     * Runs {@code id} on {@code key} for a new entity of the four machines, NODE holding {@code inner}, and answers
     * where the outer, middle and inner machines ended. When {@code free}, the inner machine finds no parent, so a
     * call of its own is not refused as detached while the middle machine is outside NODE.
     */
    private <S extends Enum<S>, T extends Enum<T>> Ends ends(GraphDefinition<Nest, InnerState, InnerId> inner,
                                                               boolean free, MachineKey<Nest, S, T> key, T id) {
        GraphDefinition<Nest, MiddleState, MiddleId> middle = middle(inner, free);
        GraphDefinition<Nest, OuterState, OuterId> outer = StateGraph.define(OUTER)
                .initial(OuterState.HOLDING).terminal(OuterState.DONE)
                .statePolicy(OuterState.HOLDING, Reason.IT_WAITS_FOR_THE_MIDDLE_MACHINE)
                .transition(OuterId.FINISH, OuterState.HOLDING, OuterState.DONE)
                    .action(new ActionName("Exit"), outerExit)
                    .endTransition()
                .submachine(OuterState.HOLDING, middle, Optional::of, parentOfMiddle)
                    .exit(MiddleState.NODE, OuterId.FINISH).exit(MiddleState.CLOSED, OuterId.FINISH).endSubmachine()
                .build();
        Nest nest = new Nest();
        try (MachineRegistry registry = MachineRegistry.builder()
                .add(StateMachines.from(outer).state((Nest each) -> each.outer,
                        (Nest each, OuterState state) -> each.outer = state).identity((Nest each) -> ONLY_ID))
                .add(StateMachines.from(middle).state((Nest each) -> each.middle,
                        (Nest each, MiddleState state) -> each.middle = state).identity((Nest each) -> ONLY_ID))
                .add(StateMachines.from(inner).state((Nest each) -> each.inner,
                        (Nest each, InnerState state) -> each.inner = state).identity((Nest each) -> ONLY_ID))
                .add(StateMachines.from(leaf).state((Nest each) -> each.leaf,
                        (Nest each, LeafState state) -> each.leaf = state).identity((Nest each) -> ONLY_ID))
                .build()) {
            registry.of(key).execute(nest, id);
        }
        return new Ends(nest.outer, nest.middle, nest.inner);
    }

    @Test
    void aStepThatStaysInTheBoundTerminalStateRunsTheOuterExit() {
        assertEquals(new Ends(OuterState.DONE, MiddleState.NODE, InnerState.RUNNING),
                ends(inner(Optional.empty()), false, MIDDLE, MiddleId.ENTER));
    }

    @Test
    void aStepWhoseInnerMachineEndsAsItStartsLeavesTheOuterMachineWhereItWas() {
        assertEquals(new Ends(OuterState.HOLDING, MiddleState.AFTER, InnerState.DONE),
                ends(inner(Optional.of(InnerId.FINISH)), false, MIDDLE, MiddleId.ENTER));
    }

    /** The leaf ends as it starts too, but its exit only pauses the inner machine: the middle one stays in NODE. */
    @Test
    void anExitOfTheLeafThatDoesNotEndTheInnerMachineRunsTheOuterExitToo() {
        assertEquals(new Ends(OuterState.DONE, MiddleState.NODE, InnerState.PAUSED),
                ends(inner(Optional.of(InnerId.PAUSE)), false, MIDDLE, MiddleId.ENTER));
    }

    /**
     * The inner machine's own action moves the middle one into NODE, which starts the inner machine again while its
     * step is in flight: the leaf it starts runs no exit yet, the middle machine stays in NODE, and the outer exit
     * runs. The leaf's exit runs at the end of the inner step.
     */
    @Test
    void anInnerMachineInFlightRunsNoExitOfItsLeafSoTheOuterExitRuns() {
        retry.behaviour = (TransitionContext<Nest, InnerState, InnerId> ctx) -> {
            ctx.cascade(MIDDLE, ctx.entity(), MiddleId.ENTER);
            return ActionOutcome.ok();
        };
        assertEquals(new Ends(OuterState.DONE, MiddleState.NODE, InnerState.PAUSED),
                ends(inner(Optional.of(InnerId.PAUSE)), true, INNER, InnerId.RETRY));
    }

    /**
     * NODE's own exit leads back to NODE, where the inner machine only pauses, so the middle machine ends its step
     * where it entered: the outer exit runs, once.
     */
    @Test
    void anExitThatComesBackToTheNodeRunsTheOuterExitOnce() {
        assertEquals(new Ends(OuterState.DONE, MiddleState.NODE, InnerState.PAUSED), endsOfALoop());
        assertEquals(1, outerExit.calls.size());
    }

    /** The step that entered NODE found the outer machine, so its exit runs even if NODE's own exit finds none. */
    @Test
    void theOuterExitIsTheOneOfTheParentTheEnteringStepFound() {
        List<Nest> asked = new ArrayList<>();
        parentOfMiddle = (Nest nest) -> {
            asked.add(nest);
            return asked.size() == 1 ? Optional.of(nest) : Optional.empty();
        };
        assertEquals(new Ends(OuterState.DONE, MiddleState.NODE, InnerState.PAUSED), endsOfALoop());
        assertEquals(2, asked.size());
    }

    /** Enters NODE, whose own exit leads back to it; the inner machine finishes the first time and pauses the next. */
    private Ends endsOfALoop() {
        left = MiddleState.NODE;
        finish.behaviour = (TransitionContext<Nest, InnerState, InnerId> ctx) ->
                finish.calls.size() == 1 ? ActionOutcome.ok() : ActionOutcome.failed("it does not finish twice");
        return ends(inner(Optional.of(InnerId.FINISH)), true, MIDDLE, MiddleId.ENTER);
    }
}
