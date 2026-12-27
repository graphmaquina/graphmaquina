package io.github.graphmaquina.fixtures;

import java.nio.file.Path;

/** The checkout whose sources the tests of the whole library read. */
public final class Repository {

    private Repository() { }

    /** Its root, which the build names in {@code graphmaquina.repository}. */
    public static Path root() {
        return Path.of(System.getProperty("graphmaquina.repository"));
    }
}
