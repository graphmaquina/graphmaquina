package io.github.graphmaquina.maven;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ProcessorPath} reaches the processor on every path on which javac runs it, however the path or the
 * {@code Class-Path} of a manifest names its jar: a path it did not reach would refuse a build javac compiles. Each
 * test first runs the javac of this JVM on the path, then asks the plugin.
 */
class ProcessorPathReachTest {

    private static final String PROBE = """
            package p;
            @javax.annotation.processing.SupportedAnnotationTypes("*")
            public class Probe extends javax.annotation.processing.AbstractProcessor {
                @Override
                public boolean process(java.util.Set<? extends javax.lang.model.element.TypeElement> annotations,
                        javax.annotation.processing.RoundEnvironment round) {
                    if (round.processingOver()) {
                        System.out.println("probe ran");
                    }
                    return false;
                }
            }
            """;

    @TempDir
    Path directory;

    @BeforeEach
    void compileTheProcessor() throws IOException, InterruptedException {
        Path source = Files.writeString(directory.resolve("Probe.java"), PROBE);
        run(PomArgument.PROC_NONE.words().get(0), "-d", directory.resolve("classes").toString(), source.toString());
        Files.createDirectories(directory.resolve("lib"));
    }

    @Test
    void aJarBelowADirectoryWhoseNameEndsInAnExclamationMark() throws Exception {
        Files.createDirectories(directory.resolve("wow!"));
        assertReached(processorJar(Path.of("wow!/processor.jar")));
    }

    @Test
    void aClassPathUrlThatNamesTheLocalHost() throws Exception {
        Path processor = processorJar(Path.of("lib/processor.jar"));
        assertReached(pathingJar("file://localhost" + processor.toUri().getRawPath()));
        assertReached(pathingJar("file://LocalHost" + processor.toUri().getRawPath()));
    }

    @Test
    void aClassPathNameThatHoldsAQuestionMark() throws Exception {
        processorJar(Path.of("lib/what?.jar"));
        assertReached(pathingJar("lib/what?.jar"));
    }

    @Test
    void aClassPathNameThatEndsInAFragment() throws Exception {
        processorJar(Path.of("lib/processor.jar"));
        assertReached(pathingJar("lib/processor.jar#v1"));
    }

    private void assertReached(Path entry) throws IOException, InterruptedException {
        Path source = Files.writeString(directory.resolve("X.java"), "class X { }\n");
        String output = run("-d", directory.resolve("out").toString(), "-processorpath", entry.toString(),
                "-processor", "p.Probe", source.toString());
        assertTrue(output.contains("probe ran"), "javac itself did not run the processor: " + output);
        assertTrue(ProcessorPath.reaches(List.of(entry), ProcessorPathTest.FILE, Runtime.version().feature()),
                "javac runs the processor from " + entry + ", and the plugin says the path does not reach it");
    }

    private static String run(String... arguments) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(JavaHome.running().javac().toString()));
        command.addAll(List.of(arguments));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        process.waitFor();
        return output;
    }

    /** Writes a jar at {@code name}, relative to the directory, that holds the processor. */
    private Path processorJar(Path name) throws IOException {
        Path jar = directory.resolve(name);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest())) {
            out.putNextEntry(new JarEntry(ProcessorPathTest.FILE.value()));
            out.write(Files.readAllBytes(directory.resolve("classes").resolve(ProcessorPathTest.FILE.value())));
            out.closeEntry();
        }
        return jar;
    }

    /** Writes a jar that holds nothing but a manifest whose {@code Class-Path} is {@code classPath}. */
    private Path pathingJar(String classPath) throws IOException {
        Manifest manifest = manifest();
        manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, classPath);
        Path jar = directory.resolve(ProcessorJars.PATHING);
        new JarOutputStream(Files.newOutputStream(jar), manifest).close();
        return jar;
    }

    /** A manifest that declares its version and nothing else. */
    private static Manifest manifest() {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        return manifest;
    }
}
