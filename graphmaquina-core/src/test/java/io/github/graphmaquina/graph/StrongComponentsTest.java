package io.github.graphmaquina.graph;

import static io.github.graphmaquina.fixtures.Letters.A;
import static io.github.graphmaquina.fixtures.Letters.B;
import static io.github.graphmaquina.fixtures.Letters.C;
import static io.github.graphmaquina.fixtures.Letters.D;
import static io.github.graphmaquina.fixtures.Letters.Z;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * Components and cycle witnesses of a {@link Graph}: declaration order, membership decided by the graph, witnesses of
 * sets that are not one component, large inputs and refusals; also {@code inducedSubgraph}.
 */
class StrongComponentsTest {

    /** Equality is by stable id; labels expose which equal instance the witness returns. */
    private record LabelledNode(int id, String label) {
        @Override public boolean equals(Object other) {
            return other instanceof LabelledNode node && id == node.id;
        }
        @Override public int hashCode() { return id; }
        @Override public String toString() { return label; }
    }

    /** {@code size} nodes, each named after its place. */
    private static List<StateName> numbered(int size) {
        return IntStream.range(0, size).mapToObj((int at) -> new StateName("n" + at)).toList();
    }

    /**
     * Membership is decided by the graph alone, so the component is never asked about null: a {@code Set.of}, whose
     * {@code contains(null)} throws, gets the same witness as any other set.
     */
    @Test void aComponentWhoseContainsRejectsNullIsWitnessedLikeAnyOther() {
        Graph<StateName> graph = Graph.of(List.of(A), List.of(new GraphEdge<>(A, A)));
        assertEquals(List.of(A, A), StrongComponents.cycleWitness(graph, Set.of(A)));
        assertEquals(List.of(A, A),
                StrongComponents.cycleWitness(graph, new LinkedHashSet<>(List.of(A))));
    }

    @Test void witnessesStartWithTheFirstDeclaredEqualRepresentative() {
        LabelledNode a = new LabelledNode(1, "declared A");
        LabelledNode duplicate = new LabelledNode(1, "duplicate A");
        LabelledNode b = new LabelledNode(2, "declared B");
        LabelledNode callerA = new LabelledNode(1, "caller A");
        LabelledNode callerB = new LabelledNode(2, "caller B");
        for (boolean selfLoop : List.of(true, false)) {
            Graph<LabelledNode> graph = Graph.of(List.of(a, duplicate, b), selfLoop
                    ? List.of(new GraphEdge<>(a, a))
                    : List.of(new GraphEdge<>(a, b), new GraphEdge<>(b, a)));
            Set<LabelledNode> component = selfLoop ? Set.of(callerA) : Set.of(callerB, callerA);
            List<LabelledNode> witness = StrongComponents.cycleWitness(graph, component);
            assertSame(a, witness.getFirst());
            assertEquals(selfLoop ? "[declared A, declared A]" : "[declared A, declared B, declared A]",
                    witness.toString());
            Set<LabelledNode> sorted = new TreeSet<>(Comparator.comparingInt(LabelledNode::id).reversed());
            sorted.addAll(component);
            assertEquals(witness.toString(), StrongComponents.cycleWitness(graph, sorted).toString());
        }
    }

    private static Graph<StateName> topology(List<StateName> nodes,
            List<DirectedEdge<StateName, TransitionName>> edges) {
        return DirectedGraph.of(nodes, edges).topology();
    }

    private static DirectedEdge<StateName, TransitionName> edge(StateName from, StateName to) {
        return new DirectedEdge<>(from, new TransitionName(from + ">" + to), to);
    }

    @Test void componentsFollowDeclarationOrder() {
        Graph<StateName> graph = topology(List.of(A, B, C, D),
                List.of(edge(A, B), edge(B, A), edge(B, C), edge(C, D)));
        assertEquals(List.of(Set.of(A, B), Set.of(C), Set.of(D)), StrongComponents.find(graph));
    }

    @Test void parallelEdgesDoNotChangeTheComponents() {
        DirectedEdge<StateName, TransitionName> first = new DirectedEdge<>(A, new TransitionName("one"), B);
        DirectedEdge<StateName, TransitionName> second = new DirectedEdge<>(A, new TransitionName("two"), B);
        Graph<StateName> graph = topology(List.of(A, B), List.of(first, second, edge(B, A)));
        assertEquals(List.of(Set.of(A, B)), StrongComponents.find(graph));
    }

    @Test void witnessCloseTheCycleOnItsFirstNode() {
        Graph<StateName> graph = topology(List.of(A, B, C),
                List.of(edge(A, B), edge(B, C), edge(C, A)));
        assertEquals(List.of(A, B, C, A), StrongComponents.cycleWitness(graph, Set.of(A, B, C)));
    }

    @Test void selfLoopIsItsOwnWitness() {
        Graph<StateName> graph = topology(List.of(A), List.of(edge(A, A)));
        assertEquals(List.of(A, A), StrongComponents.cycleWitness(graph, Set.of(A)));
    }

    @Test void anAcyclicComponentHasNoWitness() {
        Graph<StateName> graph = topology(List.of(A, B), List.of(edge(A, B)));
        assertThrows(IllegalArgumentException.class, () -> StrongComponents.cycleWitness(graph, Set.of(A)));
    }

    /**
     * The search starts at the first declared member but closes on the first back edge it meets, which here is a
     * sub-cycle that leaves {@code A} out. This is the documented selection, not an accident to be corrected.
     */
    @Test void keepsFirstBackEdgeWitness() {
        Graph<StateName> graph = Graph.of(List.of(A, B, C), List.of(
                new GraphEdge<>(A, B), new GraphEdge<>(B, C),
                new GraphEdge<>(C, B), new GraphEdge<>(C, A)));
        assertEquals(List.of(B, C, B),
                StrongComponents.cycleWitness(graph, Set.of(A, B, C)));
    }

    @Test void theComponentIterationOrderDoesNotChangeTheWitness() {
        Graph<StateName> graph = topology(List.of(A, B, C),
                List.of(edge(A, B), edge(B, C), edge(C, A)));
        Set<StateName> declared = new LinkedHashSet<>(List.of(A, B, C));
        Set<StateName> reversed = new LinkedHashSet<>(List.of(C, B, A));
        Set<StateName> sortedBackwards = new TreeSet<>(Comparator.reverseOrder());
        sortedBackwards.addAll(List.of(A, B, C));
        assertEquals(List.of(A, B, C, A), StrongComponents.cycleWitness(graph, declared));
        assertEquals(List.of(A, B, C, A), StrongComponents.cycleWitness(graph, reversed));
        assertEquals(List.of(A, B, C, A), StrongComponents.cycleWitness(graph, sortedBackwards));
    }

    @Test void anEmptyComponentIsRejectedBeforeAnythingElse() {
        Graph<StateName> graph = topology(List.of(A), List.of(edge(A, A)));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> StrongComponents.cycleWitness(graph, Set.of()));
        assertEquals("an empty component holds no cycle", error.getMessage());
    }

    @Test void aMemberOutsideTheGraphNamesTheWholeComponent() {
        Graph<StateName> graph = topology(List.of(A, B), List.of(edge(A, B), edge(B, A)));
        Set<StateName> component = new LinkedHashSet<>(List.of(A, Z));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> StrongComponents.cycleWitness(graph, component));
        assertEquals("the component [A, Z] holds a node outside the graph", error.getMessage());
    }

    @Test void aComponentWhoseMembershipDisagreesWithEqualsIsRejected() {
        Graph<StateName> graph = Graph.of(List.of(A, B),
                List.of(new GraphEdge<>(A, B), new GraphEdge<>(B, A)));
        Set<StateName> component = new TreeSet<>(
                Comparator.comparing(StateName::value, String.CASE_INSENSITIVE_ORDER));
        component.addAll(List.of(new StateName("a"), new StateName("b")));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> StrongComponents.cycleWitness(graph, component));
        assertEquals("the component [a, b] holds a node outside the graph", error.getMessage());
    }

    @Test void anIdentityComponentWithEqualButDistinctMembersIsAccepted() {
        Graph<StateName> graph = Graph.of(List.of(A, B),
                List.of(new GraphEdge<>(A, B), new GraphEdge<>(B, A)));
        Set<StateName> component = Collections.newSetFromMap(new IdentityHashMap<>());
        component.add(new StateName(A.value()));
        component.add(B);
        List<StateName> witness = StrongComponents.cycleWitness(graph, component);
        assertEquals(List.of(A, B, A), witness);
        assertSame(A, witness.get(0));
    }

    @Test void aComponentWithoutACycleNamesTheWholeComponent() {
        Graph<StateName> graph = topology(List.of(A, B), List.of(edge(A, B)));
        Set<StateName> component = new LinkedHashSet<>(List.of(A));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> StrongComponents.cycleWitness(graph, component));
        assertEquals("the component [A] holds no cycle", error.getMessage());
    }

    /**
     * A set that is not one component can hold a cycle its first member does not reach. The search then goes on
     * from the next member not yet visited, in declared order, instead of calling the set acyclic.
     */
    @Test void aCycleTheFirstMemberDoesNotReachIsStillWitnessed() {
        Graph<StateName> apart = Graph.of(List.of(A, B, C),
                List.of(new GraphEdge<>(B, C), new GraphEdge<>(C, B)));
        assertEquals(List.of(B, C, B), StrongComponents.cycleWitness(apart, Set.of(A, B, C)));
        Graph<StateName> after = Graph.of(List.of(A, B, C),
                List.of(new GraphEdge<>(A, B), new GraphEdge<>(C, C)));
        assertEquals(List.of(C, C), StrongComponents.cycleWitness(after, Set.of(C, B, A)));
        Graph<StateName> chain = Graph.of(List.of(A, B), List.of(new GraphEdge<>(A, B)));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> StrongComponents.cycleWitness(chain, new LinkedHashSet<>(List.of(A, B))));
        assertEquals("the component [A, B] holds no cycle", error.getMessage());
    }

    @Test void manySmallComponentsEachWitnessTheirOwnSelfLoop() {
        List<StateName> nodes = numbered(500);
        List<DirectedEdge<StateName, TransitionName>> edges = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            edges.add(new DirectedEdge<>(nodes.get(i), new TransitionName("loop" + i), nodes.get(i)));
            if (i + 1 < 500) {
                edges.add(edge(nodes.get(i), nodes.get(i + 1)));
            }
        }
        Graph<StateName> graph = topology(nodes, edges);
        List<Set<StateName>> components = StrongComponents.find(graph);
        assertEquals(500, components.size());
        for (int i = 0; i < 500; i++) {
            assertEquals(List.of(nodes.get(i), nodes.get(i)),
                    StrongComponents.cycleWitness(graph, components.get(i)));
        }
    }

    @Test void theWitnessIsImmutable() {
        Graph<StateName> graph = topology(List.of(A, B), List.of(edge(A, B), edge(B, A)));
        List<StateName> witness = StrongComponents.cycleWitness(graph, Set.of(A, B));
        assertEquals(List.of(A, B, A), witness);
        assertThrows(UnsupportedOperationException.class, () -> witness.add(C));
    }

    @Test void twentyThousandNodesNeitherRecurseNorGoQuadratic() {
        List<StateName> nodes = numbered(20_000);
        List<DirectedEdge<StateName, TransitionName>> edges = new ArrayList<>();
        for (int i = 0; i < 19_999; i++) {
            edges.add(edge(nodes.get(i), nodes.get(i + 1)));
        }
        Graph<StateName> chain = topology(nodes, edges);
        assertEquals(20_000, StrongComponents.find(chain).size());

        edges.add(edge(nodes.get(19_999), nodes.get(0)));
        Graph<StateName> ring = topology(nodes, edges);
        List<Set<StateName>> components = StrongComponents.find(ring);
        assertEquals(1, components.size());
        assertEquals(20_000, components.get(0).size());
        List<StateName> witness = StrongComponents.cycleWitness(ring, components.get(0));
        assertEquals(20_001, witness.size());
        assertEquals(witness.get(0), witness.get(witness.size() - 1));
    }

    @Test void inducedSubgraphKeepsOnlyTheEdgesWithBothEndpoints() {
        Graph<StateName> graph = topology(List.of(A, B, C),
                List.of(edge(A, B), edge(B, C), edge(C, A)));
        Graph<StateName> restricted = graph.inducedSubgraph(List.of(B, C));
        assertEquals(Set.of(B, C), restricted.nodes());
        assertEquals(Set.of(C), restricted.successors(B));
        assertTrue(restricted.successors(C).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> graph.inducedSubgraph(List.of(Z)));
    }
}
