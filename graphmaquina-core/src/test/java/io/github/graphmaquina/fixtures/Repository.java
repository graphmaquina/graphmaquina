package io.github.graphmaquina.fixtures;

import java.nio.file.Path;

/** The checkout whose sources the tests of the whole library read. */
public final class Repository {

    /** Where a module has its production code. */
    public static final Path PRODUCTION = Path.of("src/main/java");

    /** Where a module has its tests. */
    public static final Path TESTS = Path.of("src/test/java");

    private Repository() { }

    /** Its root, which the build names in {@code graphmaquina.repository}. */
    public static Path root() {
        return Path.of(System.getProperty("graphmaquina.repository"));
    }
}
