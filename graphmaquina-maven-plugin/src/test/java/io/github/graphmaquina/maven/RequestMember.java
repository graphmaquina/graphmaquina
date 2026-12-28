package io.github.graphmaquina.maven;

import lombok.RequiredArgsConstructor;

/** The members of the request of a generation the tests read, by the names the generator looks them up under. */
@RequiredArgsConstructor
enum RequestMember {

    PROJECT_DIRECTORY("projectDirectory"),
    CLASSPATH("classpath"),
    COMPILATION_ID("compilationId"),
    RELEASE("release"),
    ENCODING("encoding");

    private final String spelling;

    @Override
    public String toString() {
        return spelling;
    }
}
