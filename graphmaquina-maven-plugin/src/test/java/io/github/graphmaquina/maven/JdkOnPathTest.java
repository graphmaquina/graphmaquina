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

    @TempDir
    Path directory;

    @Test
    void aFileThatIsNotExecutableIsNotTheLauncher() throws Exception {
        file("one/tool", "notes\n", false);
        file("two/tool", SCRIPT, true);
        assertSameLauncher(directory.resolve("one") + ":" + directory.resolve("two"));
    }

    @Test
    void anExeIsNotTheLauncherOfABareNameOutsideWindows() throws Exception {
        file("one/tool.exe", SCRIPT, true);
        file("two/tool", SCRIPT, true);
        assertSameLauncher(directory.resolve("one") + ":" + directory.resolve("two"));
    }

    @Test
    void anEmptyEntryIsTheDirectoryTheProcessStartsIn() throws Exception {
        file("project/tool", SCRIPT, true);
        file("two/tool", SCRIPT, true);
        assertSameLauncher(":" + directory.resolve("two"));
    }

    @Test
    void anEmptyEntryAtTheEndIsTheDirectoryTheProcessStartsInToo() throws Exception {
        file("project/tool", SCRIPT, true);
        assertSameLauncher(directory.resolve("two") + ":/bin:");
    }

    @Test
    void aRelativeEntryIsFoundFromTheDirectoryTheProcessStartsIn() throws Exception {
        file("project/tools/tool", SCRIPT, true);
        assertSameLauncher("tools");
    }

    /** On Windows an empty entry is no directory: the search goes on. No process can be started to compare with here. */
    @Test
    void anEmptyEntryIsSkippedOnWindows() throws Exception {
        file("project/tool", SCRIPT, true);
        file("two/tool.exe", "", false);
        assertEquals(directory.resolve("two/tool.exe").toRealPath().toString(),
                run(":" + directory.resolve("two"), "windows"));
    }

    private void assertSameLauncher(String path) throws IOException, InterruptedException {
        String output = run(path, "here");
        String[] lines = output.split("\n");
        assertTrue(lines.length == 2, output);
        assertEquals(project().resolve(lines[1]).toRealPath().toString(), lines[0],
                "the plugin must find the launcher the process start runs");
    }

    private Path project() throws IOException {
        return Files.createDirectories(directory.resolve("project")).toRealPath();
    }

    /** What {@link #main} prints for {@code system} in a JVM whose {@code PATH} is {@code path}. */
    private String run(String path, String system) throws IOException, InterruptedException {
        ProcessBuilder java = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), JdkOnPathTest.class.getName(), project().toString(),
                system);
        java.environment().put("PATH", path);
        Process process = java.redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        process.waitFor();
        return output.strip();
    }

    private void file(String name, String content, boolean executable) throws IOException {
        Path file = directory.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
        assertTrue(new File(file.toString()).setExecutable(executable));
    }

    public static void main(String[] arguments) throws IOException {
        Path project = Path.of(arguments[0]);
        if (arguments[1].equals("windows")) {
            System.out.println(Jdk.launcher(new Executable("tool"), project, true));
            return;
        }
        System.out.println(Jdk.launcher(new Executable("tool"), project));
        Process process = new ProcessBuilder("tool").directory(project.toFile()).redirectErrorStream(true).start();
        System.out.println(new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip());
    }
}
