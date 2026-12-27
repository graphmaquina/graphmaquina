package io.github.graphmaquina.maven;

import java.nio.file.Path;
import lombok.RequiredArgsConstructor;

/** The two compilations of a project, as the directories of Maven and of this plugin name them. */
@RequiredArgsConstructor
enum SourceSet {

    MAIN("main"),
    TEST("test");

    private final String spelling;

    /** The source root Maven compiles for this source set, relative to the project directory. */
    Path sourceRoot() {
        return Path.of("src", spelling, "java");
    }

    @Override
    public String toString() {
        return spelling;
    }
}
