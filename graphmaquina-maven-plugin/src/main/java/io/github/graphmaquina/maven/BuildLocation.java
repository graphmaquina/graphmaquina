package io.github.graphmaquina.maven;

import lombok.RequiredArgsConstructor;

import java.nio.file.Path;

/**
 * The directories of a compilation under the build directory of the project, each named apart for the main compilation
 * and for the test one.
 */
@RequiredArgsConstructor
enum BuildLocation {

    /** Where the generator writes the vocabulary. */
    GENERATED_SOURCES(Path.of("generated-sources/graphmaquina"), Path.of("generated-test-sources/graphmaquina")),

    /** Where the annotation processors write their sources, the default maven-compiler-plugin gives them. */
    PROCESSOR_SOURCES(Path.of("generated-sources/annotations"), Path.of("generated-test-sources/test-annotations")),

    /** The work directory, which holds the requests, the manifest and the inventories. */
    WORK(Path.of("graphmaquina/main"), Path.of("graphmaquina/test")),

    /** Where the export writes the diagrams, inside the work directory. */
    DIAGRAMS(Path.of("graphmaquina/main/dot"), Path.of("graphmaquina/test/dot"));

    private final Path main;
    private final Path test;

    /** This directory of {@code execution}, under {@code buildDirectory}. */
    Path of(Path buildDirectory, CompilerExecution execution) {
        return buildDirectory.resolve(execution == CompilerExecution.MAIN ? main : test);
    }
}
