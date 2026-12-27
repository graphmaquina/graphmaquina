package io.github.graphmaquina.codegen.fixture;

import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.source.SourceFiles;
import java.nio.file.Path;
import java.util.List;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** The generation requests of the tests, whose outputs are all directories of the project, by {@link Folder}. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class Requests {

    /** The compilation of the tests that check nothing about its name. */
    public static final CompilationId COMPILATION = new CompilationId("io.github.graphmaquina:test:main");
    /** The compilation of the main fixture of an emitter, whose sources stand under the root of this name. */
    public static final CompilationId SOURCES = new CompilationId("sources");

    /** The request of {@code compilation} for the source root {@code root}, over the classpath of the test JVM. */
    public static GenerationRequest of(Path project, Path root, CompilationId compilation) {
        return of(project, List.of(root), SourceFiles.classpath(), compilation);
    }

    /** The request of {@code compilation} for {@code sources}, files or roots, over {@code classpath}. */
    public static GenerationRequest of(Path project, List<Path> sources, List<Path> classpath,
            CompilationId compilation) {
        return new GenerationRequest(project, sources, classpath, Folder.GENERATED.in(project),
                Folder.PROCESSOR_GENERATED.in(project), Folder.CLASSES.in(project), Folder.WORK.in(project),
                compilation);
    }
}
