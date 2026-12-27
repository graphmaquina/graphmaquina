package io.github.graphmaquina.graph;

import static io.github.graphmaquina.fixtures.Letters.A;
import static io.github.graphmaquina.fixtures.Letters.B;
import static io.github.graphmaquina.fixtures.Letters.C;
import static io.github.graphmaquina.fixtures.Letters.Z;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * {@code DirectedGraph}: parallel edges and isolated nodes are kept; unknown, duplicate and null input is refused;
 * the collections are unmodifiable; and the size follows the declared edges.
 */
class DirectedGraphTest {

    private static final TransitionName GO = new TransitionName("go");

    @Test void retainsParallelEdgesAndIsolatedNodes() {
        DirectedEdge<StateName, TransitionName> first = new DirectedEdge<>(A, new TransitionName("manual"), B);
        DirectedEdge<StateName, TransitionName> second = new DirectedEdge<>(A, new TransitionName("automatic"), B);
        DirectedEdge<StateName, TransitionName> loop = new DirectedEdge<>(B, new TransitionName("touch"), B);
        DirectedGraph<StateName, TransitionName> graph =
                DirectedGraph.of(List.of(A, B, C), List.of(first, second, loop));
        assertEquals(List.of(first, second), graph.outgoing(A));
        assertEquals(List.of(first, second, loop), graph.incoming(B));
        assertEquals(List.of(A, B, C), graph.nodes());
        assertEquals(Set.of(B), graph.topology().successors(A));
        assertEquals(3, graph.edges().size());
    }

    @Test void rejectsEdgeWithUnknownEndpoint() {
        DirectedEdge<StateName, TransitionName> edge = new DirectedEdge<>(A, GO, Z);
        assertThrows(IllegalArgumentException.class, () -> DirectedGraph.of(List.of(A, B), List.of(edge)));
    }

    @Test void rejectsDuplicateNode() {
        List<DirectedEdge<StateName, TransitionName>> noEdges = List.of();
        assertThrows(IllegalArgumentException.class, () -> DirectedGraph.of(List.of(A, A), noEdges));
    }

    @Test void rejectsDuplicateIdenticalEdge() {
        DirectedEdge<StateName, TransitionName> edge = new DirectedEdge<>(A, GO, B);
        DirectedEdge<StateName, TransitionName> repeated = new DirectedEdge<>(A, GO, B);
        assertThrows(IllegalArgumentException.class,
                () -> DirectedGraph.of(List.of(A, B), List.of(edge, repeated)));
    }

    @Test void preservesEdgesSharingFromAndLabelWithDifferentTargets() {
        DirectedEdge<StateName, TransitionName> toB = new DirectedEdge<>(A, GO, B);
        DirectedEdge<StateName, TransitionName> toC = new DirectedEdge<>(A, GO, C);
        DirectedGraph<StateName, TransitionName> graph = DirectedGraph.of(List.of(A, B, C), List.of(toB, toC));
        assertEquals(List.of(toB, toC), graph.outgoing(A));
    }

    @Test void rejectsNullNode() {
        List<DirectedEdge<StateName, TransitionName>> noEdges = List.of();
        List<StateName> nodesWithNull = Arrays.asList(A, null);
        assertThrows(NullPointerException.class, () -> DirectedGraph.of(nodesWithNull, noEdges));
    }

    @Test void rejectsNullLabel() {
        assertThrows(NullPointerException.class, () -> new DirectedEdge<StateName, TransitionName>(A, null, B));
    }

    @Test void rejectsNullFrom() {
        assertThrows(NullPointerException.class, () -> new DirectedEdge<StateName, TransitionName>(null, GO, B));
    }

    @Test void rejectsNullTo() {
        assertThrows(NullPointerException.class, () -> new DirectedEdge<StateName, TransitionName>(A, GO, null));
    }

    @Test void collectionsAreUnmodifiable() {
        DirectedEdge<StateName, TransitionName> edge = new DirectedEdge<>(A, GO, B);
        DirectedGraph<StateName, TransitionName> graph = DirectedGraph.of(List.of(A, B), List.of(edge));
        assertThrows(UnsupportedOperationException.class, () -> graph.nodes().add(Z));
        assertThrows(UnsupportedOperationException.class, () -> graph.edges().add(edge));
        assertThrows(UnsupportedOperationException.class, () -> graph.outgoing(A).add(edge));
        assertThrows(UnsupportedOperationException.class, () -> graph.incoming(B).add(edge));
    }

    @Test void outgoingAndIncomingOfUnknownNodeThrow() {
        DirectedGraph<StateName, TransitionName> graph = DirectedGraph.of(List.of(A), List.of());
        assertThrows(IllegalArgumentException.class, () -> graph.outgoing(Z));
        assertThrows(IllegalArgumentException.class, () -> graph.incoming(Z));
        assertEquals("unknown node: null",
                assertThrows(IllegalArgumentException.class, () -> graph.outgoing(null)).getMessage());
    }

    /**
     * A graph of V vertices and degree explicit edges per vertex holds V x degree edges and not one more: the
     * size follows the declared edges, never the pairs of nodes.
     */
    @Test void aGraphHoldsExactlyTheDeclaredEdgesAndNeverThePairsOfNodes() {
        int vertices = 2_000;
        int degree = 8;
        List<Integer> nodes = IntStream.range(0, vertices).boxed().toList();
        List<DirectedEdge<Integer, String>> edges = new ArrayList<>();
        for (int from = 0; from < vertices; from++) {
            for (int offset = 1; offset <= degree; offset++) {
                edges.add(new DirectedEdge<>(from, "step" + offset, (from + offset) % vertices));
            }
        }
        DirectedGraph<Integer, String> graph = DirectedGraph.of(nodes, edges);
        assertEquals(vertices, graph.nodes().size());
        assertEquals(vertices * degree, graph.edges().size());
        assertEquals(degree, graph.outgoing(0).size());
        assertEquals(degree, graph.incoming(0).size());
        assertEquals(vertices * degree, graph.topology().edges().size());
    }

    @Test void printsItsEdgesWithTheirLabelsInDeclarationOrder() {
        DirectedGraph<StateName, TransitionName> graph = DirectedGraph.of(List.of(A, B),
                List.of(new DirectedEdge<>(B, new TransitionName("back"), A), new DirectedEdge<>(A, GO, B)));
        assertEquals("DirectedGraph[DirectedEdge[from=B, transition=back, to=A], "
                + "DirectedEdge[from=A, transition=go, to=B]]", graph.toString());
    }
}
