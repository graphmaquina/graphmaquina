package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.TypeName;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Producers packaged the way a build publishes them: a fixture compiled on its own through the complete lifecycle,
 * its classes and the export index its completion step wrote packed into a jar that a consumer puts on its
 * classpath, or that directory of classes itself. A test chooses the index the jar carries, or drops it.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class PublishedJars {

    /** Where a published jar, and a directory of classes, carries its export index. */
    static final String PUBLISHED = "META-INF/graphmaquina/exports.json";

    /** What the name of a class file ends with. */
    static final String CLASS_SUFFIX = ".class";
    /** The jar of the producer of a test that packs one alone. */
    static final Path PRODUCER = Path.of("producer.jar");

    /** Where the processor leaves that index until the completion step publishes it. */
    static final String PENDING = "META-INF/graphmaquina/pending-exports.json";

    /**
     * A producer compiled on its own, packaged with the index its completion step published after {@code index}
     * rewrote it.
     */
    static Path publish(Map<TypeName, String> sources, Path jar, UnaryOperator<String> index)
            throws IOException {
        return publish(sources, List.of(), jar, index);
    }

    /** The same, for a producer compiled over {@code classpath}, as a module that depends on another jar is. */
    static Path publish(Map<TypeName, String> sources, List<Path> classpath, Path jar, UnaryOperator<String> index)
            throws IOException {
        Path classes = classes(sources, classpath);
        String published = Files.readString(classes.resolve(PUBLISHED), StandardCharsets.UTF_8);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (Path file : files(classes)) {
                String name = classes.relativize(file).toString().replace(File.separatorChar, '/');
                // The completion step already removed the carrier, whose binaries belong to no jar.
                assertFalse(name.startsWith("io/github/graphmaquina/generated/bootstrap/"), name);
                if (name.equals(PUBLISHED)) {
                    continue;
                }
                out.putNextEntry(new JarEntry(name));
                out.write(Files.readAllBytes(file));
                out.closeEntry();
            }
            out.putNextEntry(new JarEntry(PUBLISHED));
            out.write(index.apply(published).getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return jar;
    }

    /** The export index a compilation of {@code sources} publishes. */
    static String publishedIndex(Map<TypeName, String> sources) throws IOException {
        return Files.readString(classes(sources, List.of()).resolve(PUBLISHED), StandardCharsets.UTF_8);
    }

    /**
     * A producer compiled on its own over {@code classpath} through the complete lifecycle: its class output, which
     * carries the export index its completion step published, as a multi-project build hands a project dependency's
     * classes to the projects that depend on it.
     */
    static Path classes(Map<TypeName, String> sources, List<Path> classpath) {
        Compilation.Prepared prepared = Compilation.prepare(sources, classpath);
        Compilation.Result result = Compilation.compilePrepared(prepared);
        assertTrue(result.success(), result.describe());
        return prepared.request().classesOutput();
    }

    /** Deletes the export index from {@code jar}, as an assembly step that drops {@code META-INF/graphmaquina} does. */
    static void stripIndex(Path jar) throws IOException {
        try (FileSystem archive = FileSystems.newFileSystem(jar)) {
            Files.delete(archive.getPath(PUBLISHED));
        }
    }

    /**
     * Moves the class file of {@code type}, a top-level type, out of the jar {@code jar} into a new jar at
     * {@code into}, as a build that keeps that type in a module of its own packs it, and returns {@code into}.
     */
    static Path moved(Path jar, TypeName type, Path into) throws IOException {
        String entry = classFile(type);
        try (FileSystem source = FileSystems.newFileSystem(jar);
                FileSystem target = created(into)) {
            Path moved = target.getPath(entry);
            Files.createDirectories(moved.getParent());
            Files.copy(source.getPath(entry), moved);
            Files.delete(source.getPath(entry));
        }
        return into;
    }

    /** The files of a new jar at {@code jar}, which is written when they are closed. */
    static FileSystem created(Path jar) throws IOException {
        return FileSystems.newFileSystem(jar, Map.of("create", "true"));
    }

    /** Where the class file of {@code type}, a top-level type, stands in a jar and in a class output. */
    static String classFile(TypeName type) {
        return type.value().replace('.', '/') + CLASS_SUFFIX;
    }

    /** Every file under {@code root}, in a stable order. */
    private static List<Path> files(Path root) {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile).sorted().toList();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
