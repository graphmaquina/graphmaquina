package io.github.graphmaquina.maven;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link Jdk} finds a bare name on the {@code PATH} where a process start finds it. The {@code PATH} is read from the
 * environment, so {@link #main} runs in a JVM started with the one a test sets: it prints the launcher the plugin finds
 * and then what a process started by that name prints, its own path; or, asked for Windows, that launcher alone.
 */
@DisabledOnOs(OS.WINDOWS)
class JdkOnPathTest {

    /** A tool that prints the path it was started by, with the commands of its shell alone. */
    private static final String SCRIPT = "#!/bin/sh\necho \"$0\"\n";

    /** The bare name every search here is for. */
    private static final Executable TOOL = new Executable("tool");

    /** The directory the process starts in. */
    private static final Path PROJECT = Path.of("project");

    /** The tool in {@link #PROJECT}. */
    private static final Path PROJECT_TOOL = PROJECT.resolve(TOOL.value());

    /** A directory the {@code PATH} names, beside the one the process starts in. */
    private static final Path OTHER = Path.of("two");

    /** The tool in {@link #OTHER}. */
    private static final Path OTHER_TOOL = OTHER.resolve(TOOL.value());

    @TempDir
    Path directory;

    @Test
    void aFileThatIsNotExecutableIsNotTheLauncher() throws Exception {
        file(Path.of("one/tool"), "notes\n", false);
        file(OTHER_TOOL, SCRIPT, true);
        assertSameLauncher(directory.resolve("one") + ":" + directory.resolve(OTHER));
    }

    @Test
    void anExeIsNotTheLauncherOfABareNameOutsideWindows() throws Exception {
        file(Path.of("one/tool.exe"), SCRIPT, true);
        file(OTHER_TOOL, SCRIPT, true);
        assertSameLauncher(directory.resolve("one") + ":" + directory.resolve(OTHER));
    }

    @Test
    void anEmptyEntryIsTheDirectoryTheProcessStartsIn() throws Exception {
        file(PROJECT_TOOL, SCRIPT, true);
        file(OTHER_TOOL, SCRIPT, true);
        assertSameLauncher(":" + directory.resolve(OTHER));
    }

    @Test
    void anEmptyEntryAtTheEndIsTheDirectoryTheProcessStartsInToo() throws Exception {
        file(PROJECT_TOOL, SCRIPT, true);
        assertSameLauncher(directory.resolve(OTHER) + ":/bin:");
    }

    @Test
    void aRelativeEntryIsFoundFromTheDirectoryTheProcessStartsIn() throws Exception {
        file(Path.of("project/tools/tool"), SCRIPT, true);
        assertSameLauncher("tools");
    }

    /** On Windows an empty entry is no directory: the search goes on. No process can be started to compare with here. */
    @Test
    void anEmptyEntryIsSkippedOnWindows() throws Exception {
        file(PROJECT_TOOL, SCRIPT, true);
        file(Path.of("two/tool.exe"), "", false);
        assertEquals(directory.resolve("two/tool.exe").toRealPath().toString(),
                run(":" + directory.resolve(OTHER), Platform.WINDOWS));
    }

    private void assertSameLauncher(String path) throws IOException, InterruptedException {
        String output = run(path, Platform.HERE);
        String[] lines = output.split("\n");
        assertTrue(lines.length == 2, output);
        assertEquals(project().resolve(lines[1]).toRealPath().toString(), lines[0],
                "the plugin must find the launcher the process start runs");
    }

    private Path project() throws IOException {
        return Files.createDirectories(directory.resolve(PROJECT)).toRealPath();
    }

    /** What {@link #main} prints for {@code platform} in a JVM whose {@code PATH} is {@code path}. */
    private String run(String path, Platform platform) throws IOException, InterruptedException {
        ProcessBuilder java = new ProcessBuilder(JavaHome.running().java().toString(),
                "-cp", System.getProperty("java.class.path"), JdkOnPathTest.class.getName(), project().toString(),
                platform.name());
        java.environment().put(EnvironmentVariable.PATH.name(), path);
        Process process = java.redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        process.waitFor();
        return output.strip();
    }

    private void file(Path name, String content, boolean executable) throws IOException {
        Path file = directory.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
        assertTrue(new File(file.toString()).setExecutable(executable));
    }

    public static void main(String[] arguments) throws IOException {
        Path project = Path.of(arguments[0]);
        if (Platform.valueOf(arguments[1]) == Platform.WINDOWS) {
            System.out.println(Jdk.launcher(TOOL, project, true));
            return;
        }
        System.out.println(Jdk.launcher(TOOL, project));
        Process process =
                new ProcessBuilder(TOOL.value()).directory(project.toFile()).redirectErrorStream(true).start();
        System.out.println(new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip());
    }

    /** The platform {@link #main} looks for the launcher as if it ran on. */
    private enum Platform {

        /** The one the test runs on, where a process can be started to compare with. */
        HERE,

        WINDOWS
    }
}
