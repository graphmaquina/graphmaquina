package io.github.graphmaquina.graph;

import io.github.graphmaquina.name.StateName;

/**
 * The nodes of the small graphs that the tests write by hand: names of states, as in the topology of a machine, so that
 * a node and the label of an edge are of two types.
 */
final class Letters {

    static final StateName A = new StateName("A");
    static final StateName B = new StateName("B");
    static final StateName C = new StateName("C");
    static final StateName D = new StateName("D");
    static final StateName E = new StateName("E");
    static final StateName F = new StateName("F");
    /** The node that no graph declares. */
    static final StateName Z = new StateName("Z");

    private Letters() { }
}
