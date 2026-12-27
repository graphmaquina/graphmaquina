package io.github.graphmaquina.fixtures;

import io.github.graphmaquina.name.TransitionName;

/** The transitions of the small machines that the tests write by hand over the states of {@link Letters}. */
public final class LetterEdges {

    public static final TransitionName X = new TransitionName("X");
    public static final TransitionName Y = new TransitionName("Y");
    public static final TransitionName Z = new TransitionName("Z");
    public static final TransitionName GO = new TransitionName("GO");

    private LetterEdges() { }
}
