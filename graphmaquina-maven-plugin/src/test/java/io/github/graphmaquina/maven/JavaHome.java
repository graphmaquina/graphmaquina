package io.github.graphmaquina.maven;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.NonNull;

/**
 * The home of a Java installation: the JDK running these tests, or a directory laid out like the home of another
 * installation, each of whose tools runs that tool of the JDK running these tests, so only its path tells it apart.
 *
 * @param directory the home
 */
record JavaHome(@NonNull Path directory) {

    /** The home of the JDK running these tests. */
    static JavaHome running() {
        return new JavaHome(Path.of(System.getProperty("java.home")));
    }

    /** Lays {@code directory} out like the home of another JDK, one that has no {@code release} file. */
    static JavaHome fakeJdk(Path directory) throws IOException {
        return fake(new JavaHome(directory), List.of(running().java(), running().javac()));
    }

    /** The same, with a {@code release} file that declares {@code version}. */
    static JavaHome fakeJdk(Path directory, String version) throws IOException {
        JavaHome home = fakeJdk(directory);
        Files.writeString(directory.resolve("release"), "JAVA_VERSION=\"" + version + "\"\n", StandardCharsets.UTF_8);
        return home;
    }

    /** Lays {@code directory} out like the home of a runtime, which has a {@code java} and no {@code javac}. */
    static JavaHome fakeRuntime(Path directory) throws IOException {
        return fake(new JavaHome(directory), List.of(running().java()));
    }

    /** Gives {@code home} a launcher named like each of {@code tools}, which runs it. */
    private static JavaHome fake(JavaHome home, List<Path> tools) throws IOException {
        Path bin = Files.createDirectories(home.bin());
        for (Path tool : tools) {
            Path launcher = bin.resolve(tool.getFileName());
            Files.writeString(launcher, "#!/bin/sh\nexec \"" + tool + "\" \"$@\"\n", StandardCharsets.UTF_8);
            if (!launcher.toFile().setExecutable(true)) {
                throw new IllegalStateException("cannot make " + launcher + " executable");
            }
        }
        return home;
    }

    /** The launcher of this home. */
    Path java() {
        return bin().resolve("java");
    }

    /** The compiler of this home, whether it is there or not. */
    Path javac() {
        return bin().resolve("javac");
    }

    private Path bin() {
        return directory.resolve("bin");
    }
}
