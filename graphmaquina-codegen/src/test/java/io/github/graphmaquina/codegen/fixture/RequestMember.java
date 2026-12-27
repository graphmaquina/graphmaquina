package io.github.graphmaquina.codegen.fixture;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * The members of a generation request. A build plugin and the tool agree on these names, so they are written out here
 * and never taken from the generator: a test that writes one fails if it is renamed.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public enum RequestMember {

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

    private final String text;

    /** The name of the member in the document. */
    @Override
    public String toString() {
        return text;
    }
}
