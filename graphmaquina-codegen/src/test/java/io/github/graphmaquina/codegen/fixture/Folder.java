package io.github.graphmaquina.codegen.fixture;

import java.nio.file.Path;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * The directories a test lays out in the project it generates for. The generator is told each of them and knows none
 * of these names; only {@link #METADATA} is a name of its own, written out here as its users read it.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public enum Folder {

    /** The project itself, in the tests that keep other files beside it. */
    PROJECT("project"),
    /** A root of original sources. */
    SOURCES("sources"),
    /** A root of original sources, named as a build names it. */
    SRC("src"),
    /** A root of original sources, in the tests whose generated sources go to {@link #SOURCES}. */
    ORIGINALS("originals"),
    /** A tree of sources that a symbolic link reaches. */
    SHARED("shared"),
    GENERATED("generated"),
    PROCESSOR_GENERATED("processor-generated"),
    PROCESSOR("processor"),
    CLASSES("classes"),
    WORK("work"),
    /** The sources that use what was generated. */
    USAGE("usage"),
    /** Where the project that produced a dependency was built. */
    BUILD("build"),
    /** A directory out of every root of the request. */
    OUTSIDE("outside"),
    /** A directory out of every root whose parents are out too. */
    DEEP_OUTSIDE("outside/deep/er"),
    /** The directory of the class output, or of a jar, that holds the published index. */
    METADATA("META-INF/graphmaquina");

    private final String text;

    /** This directory of {@code parent}, which may not exist yet. */
    public Path in(Path parent) {
        return parent.resolve(text);
    }
}
