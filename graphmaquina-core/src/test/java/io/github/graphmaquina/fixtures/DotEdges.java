package io.github.graphmaquina.fixtures;

/** What tests read of the edges of a state graph drawn in DOT. */
public final class DotEdges {

    private DotEdges() { }

    /** {@code inHtml}, a text already escaped, in bold, as the label of an edge writes its identifier. */
    public static String bold(String inHtml) {
        return "<b>" + inHtml + "</b>";
    }

    /** How many edges {@code dot} draws between two states: every arrow but the one into the initial state. */
    public static long count(String dot) {
        return dot.lines().filter((String line) -> line.contains("->") && !line.contains("initial ->")).count();
    }
}
