package io.github.graphmaquina.gradle;

/**
 * One argument of the Gradle command line a fixture is built with: a task, an option or the value of one. A path, a
 * source set or the name of a class is none of them, so {@link PluginFixture#run} takes none.
 */
interface BuildArgument {

    /** This argument as the command line spells it. */
    String argument();
}
