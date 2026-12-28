package io.github.graphmaquina.processor;

import java.nio.file.Path;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** The directories outside this module that the tests read, each named by the build in a system property. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
enum BuildDirectory {

    /** Both sides of the scenarios of composing machines across modules, and the three modules of the loans. */
    CROSS_MODULE("graphmaquina.crossModule"),

    /** The pages of the guide. */
    DOCS("graphmaquina.docs");

    private final String property;

    Path path() {
        return Path.of(Objects.requireNonNull(System.getProperty(property), property + " is not set"));
    }
}
