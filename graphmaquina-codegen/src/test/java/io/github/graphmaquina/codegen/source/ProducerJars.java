package io.github.graphmaquina.codegen.source;

import io.github.graphmaquina.codegen.fixture.OutputFile;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.name.TypeName;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Test support for the tests of the generator that read what a producer publishes: an export index written into a
 * directory of classes or packed into a jar, and a producer that javac alone compiled, packed into a jar together
 * with the index a test gives it.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class ProducerJars {

    /** Writes {@code index} under {@code root} as {@code file}, a published index or a pending one. */
    public static Path published(Path root, OutputFile file, ExportIndex index) throws IOException {
        Files.createDirectories(file.in(root).getParent());
        ManifestCodec.writeExports(file.in(root), index);
        return root;
    }

    /** Packs {@code index} into a jar at {@code jar}, as its entry {@code file}. */
    public static Path archived(Path jar, OutputFile file, ExportIndex index) throws IOException {
        Path staged = staged(jar.getParent(), index);
        try (OutputStream target = Files.newOutputStream(jar);
                JarOutputStream out = new JarOutputStream(target)) {
            out.putNextEntry(new JarEntry(file.toString()));
            out.write(Files.readAllBytes(staged));
            out.closeEntry();
        }
        return jar;
    }

    /**
     * Moves the class file of {@code type}, a top-level type, out of the jar {@code jar} into a new jar at
     * {@code into}, as a build that keeps that type in a module of its own packs it, and returns {@code into}.
     */
    public static Path moved(Path jar, TypeName type, Path into) throws IOException {
        try (FileSystem source = FileSystems.newFileSystem(jar);
                FileSystem target = FileSystems.newFileSystem(into, Map.of("create", "true"))) {
            Path packed = SourceFiles.classFile(source.getPath(""), type);
            Path moved = SourceFiles.classFile(target.getPath(""), type);
            Files.createDirectories(moved.getParent());
            Files.copy(packed, moved);
            Files.delete(packed);
        }
        return into;
    }

    /**
     * Compiles {@code sources} with javac alone, as {@link SourceFiles#compileToJar} does, under
     * {@code workDirectory}, and packs the classes into {@code jar} with {@code index} as its published export index.
     */
    public static Path producer(Path workDirectory, Map<TypeName, String> sources, ExportIndex index, Path jar)
            throws IOException {
        SourceFiles.compileToJar(workDirectory, sources, jar);
        Path staged = staged(workDirectory, index);
        try (FileSystem archive = FileSystems.newFileSystem(jar)) {
            Path published = archive.getPath(OutputFile.PUBLISHED_INDEX.toString());
            Files.createDirectories(published.getParent());
            Files.copy(staged, published);
        }
        return jar;
    }

    /** Writes {@code index} below {@code directory}, on its way into a jar, and returns the file. */
    private static Path staged(Path directory, ExportIndex index) throws IOException {
        Path staged = Files.createDirectories(directory.resolve("staged")).resolve("index.json");
        ManifestCodec.writeExports(staged, index);
        return staged;
    }
}
