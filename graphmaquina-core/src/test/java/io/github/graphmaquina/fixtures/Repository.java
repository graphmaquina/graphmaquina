package io.github.graphmaquina.fixtures;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import javax.tools.JavaFileObject;

/** The checkout whose sources the tests of the whole library read. */
public final class Repository {

    /** Where a module has its production code. */
    public static final Path PRODUCTION = Path.of("src/main/java");

    /** Where a module has its tests. */
    public static final Path TESTS = Path.of("src/test/java");

    /** What makes a folder of the root a module: a checkout may hold other folders with Java, which git ignores. */
    static final Path BUILD_SCRIPT = Path.of("build.gradle.kts");

    private Repository() { }

    /** Its root, which the build names in {@code graphmaquina.repository}. */
    public static Path root() {
        return Path.of(System.getProperty("graphmaquina.repository"));
    }

    /** The folder {@code sources} of every module of the checkout at {@code root} that has one, in order. */
    public static List<Path> modules(Path root, Path sources) throws IOException {
        try (Stream<Path> folders = Files.list(root)) {
            return folders.filter((Path folder) -> Files.isRegularFile(folder.resolve(BUILD_SCRIPT)))
                    .map((Path module) -> module.resolve(sources)).filter(Files::isDirectory).sorted().toList();
        }
    }

    /** Every Java source below {@code directory}, in the order of their paths. */
    public static List<Path> javaSources(Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter((Path file) -> file.toString().endsWith(JavaFileObject.Kind.SOURCE.extension))
                    .sorted().toList();
        }
    }
}
