package io.github.graphmaquina.maven;

/**
 * The phases the goals in {@link PluginGoal} are bound to by default. {@link #toString()} answers the phase as Maven
 * spells it.
 */
enum DefaultPhase {

    PROCESS_SOURCES,
    COMPILE,
    PROCESS_TEST_SOURCES,
    TEST_COMPILE;

    /** This phase, as one an execution can be bound to. */
    Phase phase() {
        return new Phase(toString());
    }

    @Override
    public String toString() {
        return Spelling.kebabCase(this).toString();
    }
}
