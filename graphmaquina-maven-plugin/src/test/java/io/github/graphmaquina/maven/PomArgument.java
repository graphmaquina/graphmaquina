package io.github.graphmaquina.maven;

import java.util.List;

/**
 * One option a test gives javac, through the compiler arguments of a POM or on its command line, with its value if it
 * takes one.
 *
 * @param words the option and its value, each one argument of javac, the text of an {@code <arg>} element in a POM
 */
record PomArgument(List<String> words) {

    static final PomArgument PROC_NONE = new PomArgument(List.of("-proc:none"));

    static final PomArgument PROC_ONLY = new PomArgument(List.of("-proc:only"));

    static final PomArgument PROC_FULL = new PomArgument(List.of("-proc:full"));

    static final PomArgument DEBUG_NONE = new PomArgument(List.of("-g:none"));

    static final PomArgument DEBUG_SOURCE = new PomArgument(List.of("-g:source"));

    /** Has javac write the classes to {@code directory}. */
    static PomArgument classOutput(String directory) {
        return new PomArgument(List.of("-d", directory));
    }

    /** Has javac write the sources of the annotation processors to {@code directory}. */
    static PomArgument sourceOutput(String directory) {
        return new PomArgument(List.of("-s", directory));
    }

    /** Has javac look for annotation processors on {@code path}, under the short name of the option. */
    static PomArgument processorPath(String path) {
        return new PomArgument(List.of("-processorpath", path));
    }

    /** The same under the long name of the option. */
    static PomArgument longProcessorPath(String path) {
        return new PomArgument(List.of("--processor-path", path));
    }

    /** The same under the long name of the option, with the path in the same argument. */
    static PomArgument joinedProcessorPath(String path) {
        return new PomArgument(List.of("--processor-path=" + path));
    }

    /** Has javac look for annotation processors on the module path {@code path}. */
    static PomArgument processorModulePath(String path) {
        return new PomArgument(List.of("--processor-module-path", path));
    }

    /** Has javac run the annotation processors {@code names} lists, separated by commas, and no other. */
    static PomArgument processors(String names) {
        return new PomArgument(List.of("-processor", names));
    }

    /** One {@code <arg>} element per word of {@code arguments}, each on a line of its own, as in the fixture POM. */
    static String elements(PomArgument... arguments) {
        StringBuilder elements = new StringBuilder();
        for (PomArgument argument : arguments) {
            for (String word : argument.words) {
                elements.append("\n                ").append(element(word));
            }
        }
        return elements.toString();
    }

    /** The {@code <arg>} element of {@code word}. */
    static String element(String word) {
        return "<arg>" + word + "</arg>";
    }
}
