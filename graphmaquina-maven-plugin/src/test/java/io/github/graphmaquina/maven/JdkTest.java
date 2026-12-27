package io.github.graphmaquina.maven;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins how {@link Jdk} finds an executable and the home and release of the JDK it belongs to: the same-JDK check
 * of the compiler compares homes, and the JDK check of the generator reads the release of the home of the
 * {@code java} it is given.
 */
class JdkTest {

    @Test
    void theHomeOfAnExecutableIsTheDirectoryAboveItsBinDirectory(@TempDir Path directory) throws IOException {
        Path java = launcher(directory, "java");

        assertTrue(Jdk.same(directory.resolve("jdk"), Jdk.home(new Executable(java.toString()), directory)));
        assertTrue(Jdk.same(directory.resolve("jdk"), Jdk.home(new Executable("jdk/bin/java"), directory)));
    }

    @Test
    void aBareNameIsFoundOnThePath(@TempDir Path directory) {
        // Every system these tests run on carries sh on its PATH, as /bin/sh at least.
        assertTrue(Files.isRegularFile(Jdk.launcher(new Executable("sh"), directory)));
        assertEquals(directory.resolve("no-such-launcher").toAbsolutePath(),
                Jdk.launcher(new Executable("no-such-launcher"), directory));
    }

    /**
     * On Windows, a launcher configured without its extension, which names no file, is the {@code .exe} beside it,
     * the file the process start runs. Elsewhere it stays the missing file it names. The Windows side is checked
     * here through the flag alone, not on Windows.
     */
    @Test
    void aLauncherWithoutItsExtensionIsTheExeBesideItOnWindows(@TempDir Path directory) throws IOException {
        Path exe = launcher(directory, "java.exe");
        Path unextended = directory.resolve("jdk/bin/java");
        Executable configured = new Executable(unextended.toString());

        assertEquals(exe.toRealPath(), Jdk.launcher(configured, directory, true));
        assertEquals(unextended.toAbsolutePath(), Jdk.launcher(configured, directory, false));
        assertEquals(directory.resolve("jdk/bin/java.cmd").toAbsolutePath(),
                Jdk.launcher(new Executable(directory.resolve("jdk/bin/java.cmd").toString()), directory, true));
    }

    /** Only a name without a dot is completed on Windows, and one that starts with a dot has one. */
    @Test
    void aNameThatStartsWithADotIsNotCompletedOnWindows(@TempDir Path directory) throws IOException {
        Files.writeString(directory.resolve(".java.exe"), "", StandardCharsets.UTF_8);
        Path configured = directory.resolve(".java").toAbsolutePath();

        assertEquals(configured, Jdk.launcher(new Executable(configured.toString()), directory, true));
    }

    @Test
    void twoHomesAreTheSameJdkOnlyWhenTheyAreOneDirectory(@TempDir Path directory) throws IOException {
        Path one = Files.createDirectories(directory.resolve("one"));
        Path other = Files.createDirectories(directory.resolve("other"));

        assertTrue(Jdk.same(one, directory.resolve("other/../one")));
        assertFalse(Jdk.same(one, other));
    }

    @Test
    void homesThatDoNotExistAreComparedByTheirPaths(@TempDir Path directory) {
        Path absent = directory.resolve("absent");

        assertTrue(Jdk.same(absent, directory.resolve("no-such/../absent")));
        assertFalse(Jdk.same(absent, directory.resolve("other-absent")));
    }

    @Test
    void theReleaseIsTheFeatureVersionTheReleaseFileDeclares(@TempDir Path directory) throws IOException {
        assertEquals(21, release(directory.resolve("modern"), "JAVA_VERSION=\"21.0.9\"\n"));
        assertEquals(17, release(directory.resolve("plain"), "JAVA_VERSION=\"17\"\n"));
        assertEquals(8, release(directory.resolve("legacy"), "JAVA_VERSION=\"1.8.0_392\"\n"));
        assertEquals(0, release(directory.resolve("unreadable"), "IMPLEMENTOR=\"nobody\"\n"));
        assertEquals(0, Jdk.release(directory.resolve("absent")));
    }

    /** Writes an empty launcher {@code name} into the {@code bin} directory of a JDK below {@code directory}. */
    private static Path launcher(Path directory, String name) throws IOException {
        Path launcher = Files.createDirectories(directory.resolve("jdk/bin")).resolve(name);
        Files.writeString(launcher, "", StandardCharsets.UTF_8);
        return launcher;
    }

    /** The release {@link Jdk#release} reads from a home whose release file holds {@code content}. */
    private static int release(Path home, String content) throws IOException {
        Files.createDirectories(home);
        Files.writeString(home.resolve("release"), content, StandardCharsets.UTF_8);
        return Jdk.release(home);
    }
}
