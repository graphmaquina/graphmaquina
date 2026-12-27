package io.github.graphmaquina.gradle;

import java.nio.file.Path;
import java.util.List;

/**
 * The operations of the generator that the plugin runs, one per process. {@link #toString()} answers the name an
 * operation has on the generator's command line, the constant's in lower case with dashes, which is also the one the
 * messages of the plugin use. The names are copies: {@code CodegenMain}, in {@code graphmaquina-codegen}, owns them.
 */
enum GeneratorOperation {

    /** Writes the vocabulary and the annotation manifest, before javac runs. */
    GENERATE,

    /** Retires the outputs of the previous compilation, just before javac runs. */
    PREPARE_COMPILE,

    /** Publishes what javac produced and seals its inventory, just after javac succeeded. */
    COMPLETE_COMPILE,

    /** Writes the diagram of every machine of a source set. */
    EXPORT_DOT,

    /** Prints the export index of every classpath entry that publishes one. */
    LIST_EXPORTS;

    /**
     * What follows the generator's main class on its command line to run this operation over {@code requestFile}. The
     * name of the option is a copy too, which {@code CodegenMain} owns.
     */
    List<String> renderArguments(Path requestFile) {
        return List.of(toString(), "--request", requestFile.toString());
    }

    @Override
    public String toString() {
        return Spelling.kebabCase(this).toString();
    }
}
