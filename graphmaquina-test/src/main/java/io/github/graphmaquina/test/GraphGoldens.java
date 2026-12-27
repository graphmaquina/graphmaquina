package io.github.graphmaquina.test;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.export.GraphView;
import io.github.graphmaquina.export.GraphvizExporter;
import io.github.graphmaquina.test.internal.Argument;
import io.github.graphmaquina.test.internal.Checks;
import io.github.graphmaquina.test.internal.GoldenResource;
import io.github.graphmaquina.test.internal.GoldenStore;
import io.github.graphmaquina.test.internal.LineDiff;
import io.github.graphmaquina.test.internal.Wording.Wanted;
import io.github.graphmaquina.test.snapshot.GoldenOptions;

/**
 * Compares the Graphviz DOT rendering of a graph, drawn with
 * {@link io.github.graphmaquina.export.GraphvizTheme#defaults()}, against a checked-in golden resource, and rewrites
 * that resource when the run is in update mode. A mismatch fails with the lines that changed, not with both diagrams
 * in full, so a review reads what moved.
 *
 * <p>The rendering draws every state as a node, or as a cluster that holds the child's own rendering when a
 * sub-machine is bound to it, as {@link GraphvizExporter} describes. It draws an arrow into the initial state, a
 * note linked to the state of each watch and, between states, only the declared edges: parallel identifiers
 * between the same pair of states are separate arrows, and a rejection policy is an attribute of its node rather
 * than an arrow. There is no tabular or exhaustive mode, because absence has no diagram.
 *
 * <p>This checks visual output only. Use {@link GraphAssert} and {@link GraphSnapshots} for declared
 * contracts, and outcomes and observed state for machine behavior. Diagram text is not a semantic oracle.
 *
 * <p>The default options come from {@link GoldenOptions#defaults()} and therefore from the system
 * properties; passing options explicitly reads no property at all.
 */
public final class GraphGoldens {

    private GraphGoldens() { }

    /**
     * Compares the rendering against the golden {@code resourceSpelling} names, with the default options. A malformed
     * name is reported before the system properties are read, so it is never hidden by a mistake in them.
     */
    public static void assertMatches(GraphDefinition<?, ?, ?> definition, String resourceSpelling) {
        GoldenResource resource = new GoldenResource(resourceSpelling);
        assertMatches(definition, resource, GoldenOptions.defaults());
    }

    /**
     * Compares the rendering against the golden {@code resourceSpelling} names, through {@code options}. In update mode
     * a missing or different golden is written instead of failing the check.
     *
     * @throws GraphAssertionError if the definition is null or, in read mode, the resource is missing, names
     *     a directory or holds text that differs from the rendering
     * @throws IllegalArgumentException if the resource name is malformed or, in update mode, resolves outside
     *     the source root
     * @throws IllegalStateException if the golden cannot be read or decoded, or cannot be written
     */
    public static void assertMatches(GraphDefinition<?, ?, ?> definition, String resourceSpelling,
            GoldenOptions options) {
        assertMatches(definition, new GoldenResource(resourceSpelling), options);
    }

    private static void assertMatches(GraphDefinition<?, ?, ?> definition, GoldenResource resource,
            GoldenOptions options) {
        Argument.OPTIONS.require(options);
        GraphDefinition<?, ?, ?> graph = Checks.subject(
                resource.context(), FixedProperty.CONTENT, Wanted.MATCHING_GOLDEN, definition);
        GoldenStore.assertMatches(resource, render(graph), options, LineDiff::render);
    }

    private static <E, S extends Enum<S>, T extends Enum<T>> String render(GraphDefinition<E, S, T> definition) {
        return GraphvizExporter.render(GraphView.of(definition));
    }
}
