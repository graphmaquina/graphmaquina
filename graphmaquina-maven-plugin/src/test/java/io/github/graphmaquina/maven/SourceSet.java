package io.github.graphmaquina.maven;

import java.nio.file.Path;
import lombok.RequiredArgsConstructor;

/** The two compilations of a project, as the directories of Maven and of this plugin name them. */
@RequiredArgsConstructor
enum SourceSet {

    MAIN("main"),
    TEST("test");

    /** The directory of the sources of both, relative to the project directory. */
    static final Path SOURCES = Path.of("src");

    private final String spelling;

    /** The source root Maven compiles for this source set, relative to the project directory. */
    Path sourceRoot() {
        return SOURCES.resolve(spelling).resolve("java");
    }

    @Override
    public String toString() {
        return spelling;
    }
}
