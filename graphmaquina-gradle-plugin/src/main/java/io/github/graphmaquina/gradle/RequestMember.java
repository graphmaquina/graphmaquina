package io.github.graphmaquina.gradle;

import lombok.RequiredArgsConstructor;

/**
 * The members of the JSON requests the generator reads. {@link #toString()} answers the name a member has in the
 * document. The names are copies: {@code ManifestCodec}, in {@code graphmaquina-codegen}, owns them.
 */
@RequiredArgsConstructor
enum RequestMember {

    /** The directory the compilation belongs to. */
    PROJECT_DIRECTORY("projectDirectory"),

    /** The original sources: source roots or files. */
    SOURCES("sources"),

    /** The classpath the operation reads. */
    CLASSPATH("classpath"),

    /** Where the generated vocabulary is written. */
    SOURCES_OUTPUT("sourcesOutput"),

    /** Where the annotation processor writes its own sources. */
    PROCESSOR_SOURCES_OUTPUT("processorSourcesOutput"),

    /** Where javac writes the classes. */
    CLASSES_OUTPUT("classesOutput"),

    /** Where the manifests and the inventories of the compilation live. */
    WORK_DIRECTORY("workDirectory"),

    /** The identity of the compilation. */
    COMPILATION_ID("compilationId"),

    /** The Java release of the sources, a number, when it is known. */
    RELEASE("release"),

    /** The charset of the sources, when the compilation names one. */
    ENCODING("encoding"),

    /** Where the diagrams are written. */
    OUTPUT_DIRECTORY("outputDirectory");

    private final String spelling;

    @Override
    public String toString() {
        return spelling;
    }
}
