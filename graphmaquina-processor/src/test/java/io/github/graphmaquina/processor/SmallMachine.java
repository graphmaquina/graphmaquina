package io.github.graphmaquina.processor;

import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;

/** The states and the transition that the small machines of the fixtures have, which the tests write by their names. */
final class SmallMachine {

    static final StateName OPEN = new StateName("OPEN");

    /** The state of a parent whose child runs. */
    static final StateName BOUND = new StateName("BOUND");

    static final StateName DONE = new StateName("DONE");

    static final TransitionName FINISH = new TransitionName("FINISH");

    private SmallMachine() { }
}
