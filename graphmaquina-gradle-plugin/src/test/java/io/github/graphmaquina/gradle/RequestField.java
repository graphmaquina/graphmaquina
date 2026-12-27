package io.github.graphmaquina.gradle;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The members of the JSON request of a generation, by the names the generator documents, which are also those of the
 * components of its {@code GenerationRequest}. Each is written out here, never taken from the plugin that writes it.
 */
@Getter
@RequiredArgsConstructor
enum RequestField {

    PROJECT_DIRECTORY("projectDirectory"),
    SOURCES("sources"),
    CLASSPATH("classpath"),
    SOURCES_OUTPUT("sourcesOutput"),
    PROCESSOR_SOURCES_OUTPUT("processorSourcesOutput"),
    CLASSES_OUTPUT("classesOutput"),
    WORK_DIRECTORY("workDirectory"),
    COMPILATION_ID("compilationId"),
    RELEASE("release"),
    ENCODING("encoding");

    private final String key;
}
