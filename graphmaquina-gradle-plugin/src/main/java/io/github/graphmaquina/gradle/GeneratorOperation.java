package io.github.graphmaquina.gradle;

import lombok.RequiredArgsConstructor;

/**
 * The operations of the generator that the plugin runs, one per process. {@link #toString()} answers the name an
 * operation has on the generator's command line, which is also the one the messages of the plugin use. The names are
 * copies: {@code CodegenMain}, in {@code graphmaquina-codegen}, owns them.
 */
@RequiredArgsConstructor
enum GeneratorOperation {

    /** Writes the vocabulary and the annotation manifest, before javac runs. */
    GENERATE("generate"),

    /** Retires the outputs of the previous compilation, just before javac runs. */
    PREPARE_COMPILE("prepare-compile"),

    /** Publishes what javac produced and seals its inventory, just after javac succeeded. */
    COMPLETE_COMPILE("complete-compile"),

    /** Writes the diagram of every machine of a source set. */
    EXPORT_DOT("export-dot"),

    /** Prints the export index of every classpath entry that publishes one. */
    LIST_EXPORTS("list-exports");

    private final String spelling;

    @Override
    public String toString() {
        return spelling;
    }
}
