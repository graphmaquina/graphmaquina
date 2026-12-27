package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * A synchronous machine whose calls reach an asynchronous edge only through others: finishing {@code Child} takes the
 * exit of its parent, {@code Parent}, which is synchronous as well, and what can follow from that exit is not.
 * Whichever way the asynchronous edge follows, the registry requires a timeout of {@code Child}, so the set gives it
 * the shared one and accepts one of its own. The machines share one entity, each with a state of its own.
 */
class ImplicitTimeoutTest {

    /** What can follow the exit of {@code Parent}: its graph, and that of {@code Other} where it takes part. */
    private enum Follows {

        /** The action of the exit fails, and the edge its {@code onFailure} names is asynchronous. */
        THE_FAILURE_ROUTE("BOUND, DONE, FAILED", "EXIT, LATER", """
                @GraphPeers(Child.class)
                @ParentGraph.Definition(initial = BOUND, terminals = {DONE, FAILED}, state = FlowRefs.Parent.class,
                    id = FlowRefs.Id.class)
                @ParentGraph.Transition(id = EXIT, from = BOUND, to = DONE, action = ActionsRefs.Fail.class,
                    onFailure = LATER)
                @ParentGraph.Transition(id = LATER, from = BOUND, to = FAILED, action = ActionsRefs.Later.class)
                """, "", "DONE FAILED OPEN"),

        /** The action of the exit fails with a kind whose recovery is asynchronous. */
        A_RECOVERY("BOUND, DONE, FAILED", "EXIT, LATER", """
                @GraphPeers(Child.class)
                @ParentGraph.Definition(initial = BOUND, terminals = {DONE, FAILED}, state = FlowRefs.Parent.class,
                    id = FlowRefs.Id.class)
                @ParentGraph.Transition(id = EXIT, from = BOUND, to = DONE, action = ActionsRefs.Fail.class,
                    recoveries = @ParentGraph.Recovery(kind = Actions.Down.class, transition = LATER))
                @ParentGraph.Transition(id = LATER, from = BOUND, to = FAILED, action = ActionsRefs.Later.class)
                """, "", "DONE FAILED OPEN"),

        /** The exit finishes {@code Parent}, whose own parent, {@code Other}, leaves by an asynchronous exit. */
        THE_EXIT_OF_THE_GRANDPARENT("BOUND, DONE", "EXIT", """
                @GraphPeers(Child.class)
                @ParentGraph.Definition(initial = BOUND, terminals = DONE, state = FlowRefs.Parent.class,
                    id = FlowRefs.Id.class)
                @ParentGraph.Transition(id = EXIT, from = BOUND, to = DONE)
                """, """
                @GraphPeers(Parent.class)
                @OtherGraph.Transition(id = FINISH, from = OPEN, to = DONE, action = ActionsRefs.Close.class)
                @OtherParent.Submachine(state = OPEN,
                    exits = @OtherParent.Exit(on = ParentState.DONE, transition = FINISH))
                """, "DONE DONE DONE"),

        /** The exit enters a state that holds {@code Other}, whose exit is asynchronous. */
        THE_EXIT_OF_THE_NEXT_CHILD("BOUND, HELD, DONE", "EXIT, LATER", """
                @GraphPeers({Child.class, Other.class})
                @ParentGraph.Definition(initial = BOUND, terminals = DONE, state = FlowRefs.Parent.class,
                    id = FlowRefs.Id.class)
                @ParentGraph.StatePolicy(state = HELD, otherwise = "the other child decides")
                @ParentGraph.Transition(id = EXIT, from = BOUND, to = HELD)
                @ParentGraph.Transition(id = LATER, from = HELD, to = DONE, action = ActionsRefs.Later.class)
                @ParentOther.Submachine(state = HELD,
                    exits = @ParentOther.Exit(on = OtherState.DONE, transition = LATER))
                """, "@OtherGraph.Transition(id = FINISH, from = OPEN, to = DONE)\n", "DONE HELD OPEN");

        private final String parentStates;
        private final String parentIds;
        private final String parent;
        private final String other;
        private final String left;

        Follows(String parentStates, String parentIds, String parent, String other, String left) {
            this.parentStates = parentStates;
            this.parentIds = parentIds;
            this.parent = parent;
            this.other = other;
            this.left = left;
        }
    }

    /** The scenario ends with the states the call left {@code Child}, {@code Parent} and {@code Other} in. */
    @ParameterizedTest
    @EnumSource
    void theSetTimesOutAMachineWhoseCallsReachAnAsynchronousEdgeThrough(Follows follows) throws Exception {
        Compilation.Result result = Compilation.compileTyped(sources(follows));

        assertTrue(result.success(), result.describe());
        assertEquals(follows.left, result.load(FxTypes.SCENARIO).getMethod("run").invoke(null));
    }

    private static Map<TypeName, String> sources(Follows follows) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putMachine(sources, new SimpleName("Child"), "OPEN, DONE", "FINISH", """
                @ChildGraph.Definition(initial = OPEN, terminals = DONE, state = FlowRefs.Child.class,
                    id = FlowRefs.Id.class)
                @ChildGraph.StatePolicy(state = OPEN, otherwise = "finish")
                """, """
                    @ChildGraph.Transition(id = FINISH, from = OPEN, to = DONE)
                    Outcome<Flow, ChildState, ChildId> finish(Flow flow);
                """);
        putMachine(sources, new SimpleName("Parent"), follows.parentStates, follows.parentIds, """
                @ParentGraph.StatePolicy(state = BOUND, otherwise = "the child decides")
                @ParentChild.Submachine(state = BOUND,
                    exits = @ParentChild.Exit(on = ChildState.DONE, transition = EXIT))
                """ + follows.parent, "");
        if (!follows.other.isEmpty()) {
            putMachine(sources, new SimpleName("Other"), "OPEN, DONE", "FINISH", """
                    @OtherGraph.Definition(initial = OPEN, terminals = DONE, state = FlowRefs.Other.class,
                        id = FlowRefs.Id.class)
                    @OtherGraph.StatePolicy(state = OPEN, otherwise = "it is finished")
                    """ + follows.other, "");
        } else {
            sources.put(new TypeName("fx.OtherState"), "package fx;\npublic enum OtherState { OPEN, DONE }\n");
            sources.put(new TypeName("fx.OtherId"), "package fx;\npublic enum OtherId { FINISH }\n");
        }
        putDomain(sources);
        putScenario(sources, follows.other.isEmpty() ? "" : "Other other();");
        return sources;
    }

    /** The machine {@code name} over the shared entity, with its enums, its {@code graph} and its operations. */
    private static void putMachine(Map<TypeName, String> sources, SimpleName name, String states, String ids,
            String graph, String operations) {
        sources.put(new TypeName("fx." + name + "State"),
                "package fx;\npublic enum " + name + "State { " + states + " }\n");
        sources.put(new TypeName("fx." + name + "Id"), "package fx;\npublic enum " + name + "Id { " + ids + " }\n");
        sources.put(new TypeName("fx." + name), """
                package fx;
                import io.github.graphmaquina.annotation.*;
                import io.github.graphmaquina.api.*;
                import static fx.%1$sState.*;
                import static fx.%1$sId.*;
                @GenerateGraphApi
                %2$spublic interface %1$s extends Machine<Flow, %1$sState, %1$sId> {
                %3$s}
                """.formatted(name, graph, operations));
    }

    /** The entity the machines share, and the actions of the edges that have one. */
    private static void putDomain(Map<TypeName, String> sources) {
        sources.put(FxTypes.FLOW, """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class Flow {
                    @GraphProperty private ChildState child = ChildState.OPEN;
                    @GraphProperty private ParentState parent = ParentState.BOUND;
                    @GraphProperty private OtherState other = OtherState.OPEN;
                    @GraphProperty public String id() { return "flow"; }
                    public ChildState child() { return child; }
                    public void child(ChildState state) { child = state; }
                    public ParentState parent() { return parent; }
                    public void parent(ParentState state) { parent = state; }
                    public OtherState other() { return other; }
                    public void other(OtherState state) { other = state; }
                }
                """);
        sources.put(new TypeName("fx.Actions"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.*;
                import java.util.concurrent.*;
                public final class Actions {
                    public record Down() implements FailureKind { }
                    @GraphAction public static ActionOutcome fail(
                            TransitionContext<Flow, ParentState, ParentId> context) {
                        return ActionOutcome.failed(Down.class, "down");
                    }
                    @GraphAction public static CompletionStage<ActionOutcome> later(
                            TransitionContext<Flow, ParentState, ParentId> context) {
                        return CompletableFuture.completedFuture(ActionOutcome.ok());
                    }
                    @GraphAction public static CompletionStage<ActionOutcome> close(
                            TransitionContext<Flow, OtherState, OtherId> context) {
                        return CompletableFuture.completedFuture(ActionOutcome.ok());
                    }
                }
                """);
    }

    /** The set, with the accessor {@code other} beside the two it always has, and the call that runs it. */
    private static void putScenario(Map<TypeName, String> sources, String other) {
        sources.put(new TypeName("fx.Flows"), """
                package fx;
                @io.github.graphmaquina.annotation.StateGraphs
                public interface Flows extends io.github.graphmaquina.api.Machines {
                    Child child();
                    Parent parent();
                    %s
                }
                """.formatted(other));
        sources.put(FxTypes.SCENARIO, """
                package fx;
                import java.time.Duration;
                import java.util.concurrent.TimeUnit;
                public final class Scenario {
                    public static String run() throws Exception {
                        FlowsRuntime.builder(Duration.ofSeconds(5)).build().close();
                        try (Flows flows = FlowsRuntime.builder(Duration.ofSeconds(5))
                                .asyncTimeout(Child.class, Duration.ofSeconds(4)).build()) {
                            Flow flow = new Flow();
                            flows.child().async(() -> flows.child().finish(flow)).get(10, TimeUnit.SECONDS);
                            return flow.child() + " " + flow.parent() + " " + flow.other();
                        }
                    }
                }
                """);
    }
}
