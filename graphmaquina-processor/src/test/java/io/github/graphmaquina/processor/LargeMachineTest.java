package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.TransitionAction;
import io.github.graphmaquina.api.TransitionGuard;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.dsl.TransitionBuilder;
import io.github.graphmaquina.export.GraphView;
import io.github.graphmaquina.export.GraphvizExporter;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.GuardName;
import java.lang.reflect.Constructor;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * The companion of a machine of thousands of edges compiles on a thread of the stack HotSpot gives a thread by
 * default on Linux, 1 MB, and builds the very definition the DSL builds from the same declarations.
 *
 * <p>javac attributes a chain of calls recursively, once per call, and a method holds at most 64 KB of code, so the
 * companion declares the graph one statement per declaration, the private methods {@code graphPart1},
 * {@code graphPart2}, … holding at most {@value MachineGenerator#DECLARATIONS_PER_METHOD} statements each: neither
 * the depth of a chain nor the size of a method grows with the machine. The machine here, of {@value #EDGES} edges,
 * each with an action and every tenth with a guard, is beyond both limits of a companion written as one chain.</p>
 */
class LargeMachineTest {

    private static final TypeName ITEMS_RUNTIME = new TypeName("big.ItemsRuntime");
    private static final TypeName ITEM_ACTIONS = new TypeName("big.ItemActions");
    private static final TypeName ITEM_STATUS = new TypeName("big.ItemStatus");
    private static final TypeName ITEM_TRANSITION = new TypeName("big.ItemTransition");
    private static final TypeName ITEM_REFUSAL = new TypeName("big.ItemRefusal");

    /** The field of the companion that holds the key of the machine. */
    private static final MemberName KEY = new MemberName("KEY");

    /** The first letter of every state and of every identifier, before its number. */
    private static final char STATE = 'S';
    private static final char TRANSITION = 'T';

    private static final int EDGES = 3000;
    private static final int STATES = 10;
    private static final long ONE_MEGABYTE = 1024L * 1024L;

    @Test
    void theCompanionOfThousandsOfEdgesCompilesOnAOneMegabyteStackAndBuildsTheDefinitionOfTheDsl() throws Exception {
        Map<TypeName, String> sources = machine(EDGES, Membership.STATIC);
        AtomicReference<Compilation.Result> compiled = new AtomicReference<>();
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        Thread compiler = new Thread(null, () -> {
            try {
                compiled.set(Compilation.compileTyped(sources));
            } catch (Throwable failure) {
                thrown.set(failure);
            }
        }, "javac-1m", ONE_MEGABYTE);
        compiler.start();
        compiler.join();

        assertEquals(null, thrown.get(), "the compilation threw");
        Compilation.Result result = compiled.get();
        assertTrue(result.success(), result.describe());
        String companion = result.generated(ITEMS_RUNTIME);
        assertTrue(companion.contains("private static GraphBuilder<Item, ItemStatus, ItemTransition> graphPart31("),
                companion.substring(0, 4000));
        GraphDefinition<?, ?, ?> generated =
                (GraphDefinition<?, ?, ?>) result.load(ITEMS_RUNTIME)
                        .getMethod(CompanionMembers.GRAPH.value()).invoke(null);
        GraphDefinition<?, ?, ?> dsl = twin(result, EDGES);
        assertEquals(EDGES, generated.transitions().size());
        assertEquals(GraphView.of(dsl), GraphView.of(generated));
        assertEquals(GraphvizExporter.render(GraphView.of(dsl)), GraphvizExporter.render(GraphView.of(generated)));
        assertTrue(companion.contains(
                "private static GraphBuilder<Item, ItemStatus, ItemTransition> structurePart31("),
                companion.substring(0, 4000));
        GraphDefinition<?, ?, ?> structure = CompanionMembers.structure(result, ITEMS_RUNTIME);
        assertEquals(GraphView.of(dsl), GraphView.of(structure));
    }

    /**
     * A graph of more declarations than one method makes, whose host has instance members, is split into methods
     * that each take the builder and the parameters of {@code graph(...)}, and builds the same definition as the DSL.
     */
    @Test
    void theMethodsThatDeclareAPartOfTheGraphTakeTheParametersOfTheDefinition() throws Exception {
        int edges = 150;
        Compilation.Result result = Compilation.compileTyped(machine(edges, Membership.INSTANCE));

        assertTrue(result.success(), result.describe());
        String companion = result.generated(ITEMS_RUNTIME);
        assertTrue(companion.contains("        graph = graphPart1(graph, itemActions);\n"
                + "        graph = graphPart2(graph, itemActions);\n        return graph.build();\n"), companion);
        assertTrue(companion.contains("private static GraphBuilder<Item, ItemStatus, ItemTransition> graphPart2("
                + "GraphBuilder<Item, ItemStatus, ItemTransition> graph, ItemActions itemActions)"), companion);
        Class<?> host = result.load(ITEM_ACTIONS);
        Constructor<?> constructor = host.getDeclaredConstructor();
        constructor.setAccessible(true);
        GraphDefinition<?, ?, ?> generated = (GraphDefinition<?, ?, ?>) result.load(ITEMS_RUNTIME)
                .getMethod(CompanionMembers.GRAPH.value(), host).invoke(null, constructor.newInstance());
        assertEquals(GraphView.of(twin(result, edges)), GraphView.of(generated));
    }

    /**
     * {@code structure()} of a graph of more declarations than one method makes is split the same way, into methods
     * that take the builder alone, since it binds no collaborator, and draws as {@code graph(...)} does.
     */
    @Test
    void theMethodsThatDeclareAPartOfTheStructureTakeTheBuilderAlone() throws Exception {
        int edges = 150;
        Compilation.Result result = Compilation.compileTyped(machine(edges, Membership.INSTANCE));

        assertTrue(result.success(), result.describe());
        String companion = result.generated(ITEMS_RUNTIME);
        assertTrue(companion.contains("        graph = structurePart1(graph);\n"
                + "        graph = structurePart2(graph);\n        return graph.build();\n"), companion);
        assertTrue(companion.contains("private static GraphBuilder<Item, ItemStatus, ItemTransition> structurePart2("
                + "GraphBuilder<Item, ItemStatus, ItemTransition> graph)"), companion);
        GraphDefinition<?, ?, ?> structure = CompanionMembers.structure(result, ITEMS_RUNTIME);
        assertEquals(GraphvizExporter.render(GraphView.of(twin(result, edges))),
                GraphvizExporter.render(GraphView.of(structure)));
    }

    /**
     * The machine {@code big.Items}: ten states in a line, a policy for each but the terminal one, a rejection, each
     * with a reason of its own, and {@code edges} edges, the {@code t}-th leaving state {@code t % 9} for the next one
     * through the identifier {@code Tt}, each running the action {@code advance} and every tenth asking the guard
     * {@code allowed} first, both of {@code membership} in {@code big.ItemActions}.
     */
    private static Map<TypeName, String> machine(int edges, Membership membership) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(ITEM_STATUS, EnumSources.numbered(ITEM_STATUS, STATE, STATES));
        sources.put(ITEM_TRANSITION, EnumSources.numbered(ITEM_TRANSITION, TRANSITION, edges));
        sources.put(ITEM_REFUSAL, """
                package big;
                import io.github.graphmaquina.api.RejectionReason;
                public enum ItemRefusal implements RejectionReason {
                    R0, R1, R2, R3, R4, R5, R6, R7, R8, T0_LEAVES_S0_ONLY;
                    @Override public String text() {
                        return this == T0_LEAVES_S0_ONLY ? "T0 leaves S0 only" : "no " + ordinal();
                    }
                }
                """);
        sources.put(new TypeName("big.Item"), """
                package big;
                import io.github.graphmaquina.annotation.GraphProperty;
                public final class Item {
                    @GraphProperty private ItemStatus status = ItemStatus.S0;
                    @GraphProperty public String id() { return "item"; }
                    public ItemStatus status() { return status; }
                    public void status(ItemStatus value) { status = value; }
                }
                """);
        sources.put(ITEM_ACTIONS, """
                package big;
                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.annotation.GraphGuard;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.GuardContext;
                import io.github.graphmaquina.api.GuardResult;
                import io.github.graphmaquina.api.TransitionContext;
                public final class ItemActions {
                    private ItemActions() { }
                    @GraphAction
                    public %1$sActionOutcome advance(TransitionContext<Item, ItemStatus, ItemTransition> context) {
                        return ActionOutcome.ok();
                    }
                    @GraphGuard
                    public %1$sGuardResult allowed(GuardContext<Item, ItemStatus, ItemTransition> context) {
                        return GuardResult.pass();
                    }
                }
                """.formatted(membership.modifier()));
        sources.put(new TypeName("big.Items"), facade(edges));
        return sources;
    }

    /**
     * The facade {@code big.Items}: the definition, its rejection, a policy per state but the last, and one
     * declaration per edge.
     */
    private static String facade(int edges) {
        StringBuilder facade = new StringBuilder("""
                package big;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import static big.ItemStatus.*;
                import static big.ItemTransition.*;
                @GenerateGraphApi(reasons = ItemRefusal.class)
                @ItemsGraph.Definition(initial = S0, terminals = S9, state = ItemRefs.Status.class,
                    id = ItemRefs.Id.class)
                @ItemsGraph.Reject(from = S5, transition = T0, reason = ItemRefusal.T0_LEAVES_S0_ONLY)
                """);
        for (int s = 0; s < STATES - 1; s++) {
            facade.append("@ItemsGraph.StatePolicy(state = S").append(s).append(", otherwise = ItemRefusal.R").append(s)
                    .append(")\n");
        }
        for (int t = 0; t < edges; t++) {
            int from = t % (STATES - 1);
            facade.append("@ItemsGraph.Transition(id = T").append(t).append(", from = S").append(from)
                    .append(", to = S").append(from + 1).append(", action = ItemActionsRefs.Advance.class")
                    .append(t % 10 == 0 ? ", guards = ItemActionsRefs.Allowed.class)\n" : ")\n");
        }
        return facade.append("public interface Items extends Machine<Item, ItemStatus, ItemTransition> {\n}\n")
                .toString();
    }

    /** The definition of {@link #machine} of {@code edges} edges written with the DSL, one declaration at a time. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static GraphDefinition<?, ?, ?> twin(Compilation.Result result, int edges)
            throws ReflectiveOperationException {
        Class states = result.load(ITEM_STATUS);
        Class transitions = result.load(ITEM_TRANSITION);
        Class reasons = result.load(ITEM_REFUSAL);
        MachineKey key = (MachineKey) result.load(ITEMS_RUNTIME).getField(KEY.value()).get(null);
        GraphBuilder graph = StateGraph.define(key);
        graph = graph.initial(state(states, 0));
        graph = graph.terminal(state(states, STATES - 1));
        for (int s = 0; s < STATES - 1; s++) {
            graph = graph.statePolicy(state(states, s), reason(reasons, s));
        }
        graph = graph.reject(state(states, 5), transition(transitions, 0), reason(reasons, STATES - 1));
        for (int t = 0; t < edges; t++) {
            int from = t % (STATES - 1);
            TransitionBuilder edge = graph.transition(transition(transitions, t),
                    state(states, from), state(states, from + 1));
            edge = edge.action(new ActionName("advance"), (TransitionAction) (context) -> ActionOutcome.ok());
            if (t % 10 == 0) {
                edge = edge.guard(new GuardName("allowed"), (TransitionGuard) (context) -> GuardResult.pass());
            }
            graph = edge.endTransition();
        }
        return graph.build();
    }

    /** The state of number {@code index}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Enum state(Class states, int index) {
        return Enum.valueOf(states, String.valueOf(STATE) + index);
    }

    /** The identifier of number {@code index}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Enum transition(Class transitions, int index) {
        return Enum.valueOf(transitions, String.valueOf(TRANSITION) + index);
    }

    /** The reason of number {@code index}: that of the state of that number, and after those the one of the rejection. */
    @SuppressWarnings("rawtypes")
    private static Enum reason(Class reasons, int index) {
        return (Enum) reasons.getEnumConstants()[index];
    }
}
