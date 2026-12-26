package io.github.graphmaquina.graph;

/** Tells a test of another package whether the searches of a graph run over its numbered form. */
public final class Numbering {

    private Numbering() { }

    public static boolean isNumbered(Graph<?> graph) {
        return NumberedGraph.of(graph).isPresent();
    }
}
