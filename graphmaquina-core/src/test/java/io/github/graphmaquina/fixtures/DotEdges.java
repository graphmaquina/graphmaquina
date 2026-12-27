package io.github.graphmaquina.fixtures;

/** Counts the edges of a state graph drawn in DOT. */
public final class DotEdges {

    private DotEdges() { }

    /** How many edges {@code dot} draws between two states: every arrow but the one into the initial state. */
    public static long count(String dot) {
        return dot.lines().filter((String line) -> line.contains("->") && !line.contains("initial ->")).count();
    }
}
