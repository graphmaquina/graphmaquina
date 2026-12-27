package io.github.graphmaquina.maven;

import java.util.List;

/**
 * One thing a test asks of Maven on its command line: a {@link MavenPhase}, a {@link StateGraphGoal}, a
 * {@link MavenProperty} with its value or a {@link MavenOption}. They are types rather than words, so that a misspelled
 * one does not compile.
 */
@FunctionalInterface
interface MavenArgument {

    /** The words that spell this argument on the command line, in their order. */
    List<String> words();
}
