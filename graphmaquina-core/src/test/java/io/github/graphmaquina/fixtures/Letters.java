package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.name.StateName;

/**
 * The nodes of the small graphs that the tests write by hand: names of states, as in the topology of a machine, so that
 * a node and the label of an edge, which is one of {@link LetterEdges}, are of two types.
 */
public final class Letters {

    public static final StateName A = new StateName("A");
    public static final StateName B = new StateName("B");
    public static final StateName C = new StateName("C");
    public static final StateName D = new StateName("D");
    public static final StateName E = new StateName("E");
    public static final StateName F = new StateName("F");
    /** The node that no graph declares. */
    public static final StateName Z = new StateName("Z");

    private Letters() { }
}
