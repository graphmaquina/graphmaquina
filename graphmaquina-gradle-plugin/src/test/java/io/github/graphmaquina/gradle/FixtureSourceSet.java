package io.github.graphmaquina.gradle;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.nio.file.Path;

/** The source sets whose generation and compilation the tests read the work files of. */
@RequiredArgsConstructor
enum FixtureSourceSet {

    MAIN(Path.of("build/graphmaquina/main")),
    TEST(Path.of("build/graphmaquina/test"));

    /** Where the plugin keeps the request, the manifest and the inventories by default, under the project directory. */
    @Getter
    private final Path workDirectory;
}
