package io.github.graphmaquina.export;

import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import java.util.Optional;

/**
 * The names of the views that the export tests build by hand, for which there is no enum, each with its type: a state
 * given for a transition, or a misspelt name, does not compile. {@link #move} is the edge those views have most.
 */
final class NamedViews {

    /** The machine of most of these views, drawn as X. */
    static final MachineName GRAPH = new MachineName("X");

    /** The machine of a sub-machine. */
    static final MachineName CHILD = new MachineName("Child/ChildStatus");

    static final StateName A = new StateName("A");
    static final StateName B = new StateName("B");
    static final StateName C = new StateName("C");
    static final StateName D = new StateName("D");
    static final StateName Z = new StateName("Z");

    /** A state named as the first node of a drawing is. */
    static final StateName N0 = new StateName("n0");

    static final TransitionName GO = new TransitionName("GO");
    static final TransitionName NEXT = new TransitionName("NEXT");
    static final TransitionName DONE = new TransitionName("DONE");
    static final TransitionName END = new TransitionName("END");

    /** The fallback of an edge. */
    static final TransitionName F = new TransitionName("F");

    /** The recoveries of the first and of the second rule of an edge. */
    static final TransitionName R1 = new TransitionName("R1");
    static final TransitionName R2 = new TransitionName("R2");

    /** The action of an edge that has one. */
    static final ActionName ACT = new ActionName("act");

    private NamedViews() { }

    /** The view of a manual edge with no action, no guard, no fallback and no watch. */
    static TransitionView move(StateName from, TransitionName transition, StateName to) {
        return new TransitionView(from, transition, to, TransitionKind.MOVE, Optional.empty(), List.of(), false,
                Optional.empty(), Optional.empty());
    }
}
