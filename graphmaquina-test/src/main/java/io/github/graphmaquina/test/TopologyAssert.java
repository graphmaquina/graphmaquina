package io.github.graphmaquina.test;

import io.github.graphmaquina.graph.Graph;
import io.github.graphmaquina.internal.Messages;
import io.github.graphmaquina.test.internal.Checks;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.AccessLevel;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * Chainable, typed assertion over the reachability graph of a definition, obtained from
 * {@link GraphAssert#topology()}. Its nodes are all the declared states and its edges are the declared
 * edges, with parallel identifiers between the same pair collapsed into one; a declared self-loop is a
 * self-loop here. Every expectation reports the graph's own answer rather than a reinterpretation of it:
 * reachability lists the origin only when some cycle leads back to it, a node always reaches itself in
 * zero steps, and cycles keep the order and the canonical rotation the graph produces.
 *
 * @param <S> state enum of the machine
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class TopologyAssert<S extends Enum<S>> {

    private final ViewContext context;
    private final Graph<S> actual;

    /** The nodes are every declared state, whether or not any edge reaches them. */
    public TopologyAssert<S> hasNodesExactly(@NonNull Set<S> expected) {
        Set<S> wanted = Set.copyOf(expected);
        Graph<S> graph = Checks.subject(context, FixedProperty.NODES, wanted, actual);
        Checks.equal(context, FixedProperty.NODES, wanted, graph.nodes());
        return this;
    }

    /** The destinations reachable in one step, so a state with no outgoing edge has none. */
    public TopologyAssert<S> hasSuccessorsExactly(@NonNull S from, @NonNull Set<S> expected) {
        Set<S> wanted = Set.copyOf(expected);
        ViewContext where = context.about(from);
        Graph<S> graph = Checks.subject(where, FixedProperty.SUCCESSORS, wanted, actual);
        requireNode(graph, from);
        Checks.equal(where, FixedProperty.SUCCESSORS, wanted, graph.successors(from));
        return this;
    }

    /** Everything reachable in one step or more. The origin belongs there only if a cycle leads back to it. */
    public TopologyAssert<S> hasReachableExactly(@NonNull S origin, @NonNull Set<S> expected) {
        Set<S> wanted = Set.copyOf(expected);
        ViewContext where = context.about(origin);
        Graph<S> graph = Checks.subject(where, FixedProperty.REACHABLE, wanted, actual);
        requireNode(graph, origin);
        Checks.equal(where, FixedProperty.REACHABLE, wanted, graph.reachableFrom(origin));
        return this;
    }

    /**
     * Every adjacent pair of the walk must be an edge, and the first step that is not one is reported by
     * its own index. A single-node path has no pair to check, so it holds for any node of the graph. A node
     * the graph does not have, anywhere in the walk, and an empty path are argument errors, not assertion
     * failures.
     */
    public TopologyAssert<S> hasPath(@NonNull List<S> path) {
        List<S> walk = List.copyOf(path);
        if (walk.isEmpty()) {
            throw new IllegalArgumentException("path must not be empty");
        }
        Graph<S> graph = Checks.subject(context, FixedProperty.PATH, walk, actual);
        for (S node : walk) {
            requireNode(graph, node);
        }
        for (int index = 1; index < walk.size(); index++) {
            S from = walk.get(index - 1);
            S to = walk.get(index);
            Checks.equal(context, new CheckedProperty.PathStep(index), Boolean.TRUE,
                    graph.successors(from).contains(to));
        }
        return this;
    }

    /**
     * The exact negation of {@link #hasShortestPath}, so it never holds for {@code from == to}: the graph's
     * shortest walk from a node to itself is the single node. Whether a state can come back to itself is
     * answered by {@link #hasReachableExactly}, whose reachable set excludes the origin unless a cycle
     * leads back to it.
     */
    public TopologyAssert<S> hasNoPath(@NonNull S from, @NonNull S to) {
        Optional<List<S>> none = Optional.empty();
        ViewContext where = where(from, to);
        Graph<S> graph = Checks.subject(where, FixedProperty.PATH, none, actual);
        requireNode(graph, from);
        requireNode(graph, to);
        Checks.equal(where, FixedProperty.PATH, none, graph.shortestPath(from, to));
        return this;
    }

    /** The shortest walk the graph finds, which is the single node {@code [from]} when {@code from == to}. */
    public TopologyAssert<S> hasShortestPath(@NonNull S from, @NonNull S to, @NonNull List<S> expected) {
        Optional<List<S>> wanted = Optional.of(List.copyOf(expected));
        ViewContext where = where(from, to);
        Graph<S> graph = Checks.subject(where, FixedProperty.SHORTEST_PATH, wanted, actual);
        requireNode(graph, from);
        requireNode(graph, to);
        Checks.equal(where, FixedProperty.SHORTEST_PATH, wanted, graph.shortestPath(from, to));
        return this;
    }

    public TopologyAssert<S> hasNoCycles() {
        List<List<S>> none = List.of();
        Graph<S> graph = Checks.subject(context, FixedProperty.CYCLES, none, actual);
        Checks.equal(context, FixedProperty.CYCLES, none, graph.cycles());
        return this;
    }

    /**
     * Elementary cycles in the graph's own order and rotation: each one starts at its
     * lowest-declaration-index node and does not repeat the closing node.
     */
    public TopologyAssert<S> hasCyclesExactly(@NonNull List<List<S>> expected) {
        List<List<S>> wanted = expected.stream().map(List::copyOf).toList();
        Graph<S> graph = Checks.subject(context, FixedProperty.CYCLES, wanted, actual);
        Checks.equal(context, FixedProperty.CYCLES, wanted, graph.cycles());
        return this;
    }

    private ViewContext where(S from, S to) {
        return context.route(from, to);
    }

    private static <S extends Enum<S>> void requireNode(Graph<S> graph, S node) {
        if (!graph.nodes().contains(node)) {
            throw new IllegalArgumentException(Messages.describeUnknownNode(node));
        }
    }
}
