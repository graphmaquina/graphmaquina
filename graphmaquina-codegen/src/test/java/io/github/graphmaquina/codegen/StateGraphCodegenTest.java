package io.github.graphmaquina.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.FxSources;
import io.github.graphmaquina.codegen.fixture.OtherPackages;
import io.github.graphmaquina.codegen.fixture.OutputFile;
import io.github.graphmaquina.codegen.fixture.Refusal;
import io.github.graphmaquina.codegen.fixture.Requests;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.source.ProducerJars;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the order of one generation: the export indexes of the dependencies are read and checked before any peer
 * is resolved or any source is emitted, so a fault of a dependency is reported before a fault of the compilation's
 * own sources. What it leaves on disk names the enum of a machine's rejection reasons in the vocabulary alone.
 */
class StateGraphCodegenTest {

    @TempDir
    Path project;

    /**
     * The machine {@code _1machine} normalizes to no valid type name, which the emitter refuses with {@code SG603}, as
     * the control without the dependency shows. With a dependency whose index another tool version wrote, that index
     * is what is reported.
     */
    @Test
    void aDependencyIndexErrorComesBeforeAnEmissionError() throws IOException {
        Path root = Folder.SOURCES.in(project);
        SourceFiles.write(root, Map.of(Fx.UNNAMEABLE, FxSources.UNNAMEABLE));
        Path jar = ProducerJars.archived(project.resolve("libs/other.jar"), OutputFile.PUBLISHED_INDEX,
                new ExportIndex(GenerationFiles.SCHEMA_VERSION, Fx.OTHER_TOOL,
                OtherPackages.LIBRARY, new GenerationModel(List.of(), List.of()), List.of()));
        CodegenException control = assertThrows(CodegenException.class,
                () -> StateGraphCodegen.generate(request(root, List.of())));
        assertEquals(DiagnosticCode.SG603, control.code());

        CodegenException failure = assertThrows(CodegenException.class,
                () -> StateGraphCodegen.generate(request(root, List.of(jar))));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("the StateGraph export index published by " + jar.toAbsolutePath().normalize()
                + " was written by tool version 0.0.0-other; this tool is " + ToolVersion.current(),
                failure.getMessage());
    }

    /**
     * Only the vocabulary names the enum of a machine's rejection reasons. The manifest, which holds the export index
     * the processor publishes and is the one other file a generation writes, does not.
     */
    @Test
    void writesTheReasonEnumOfAMachineInItsVocabularyOnly() throws IOException {
        Path root = Folder.SOURCES.in(project);
        SourceFiles.write(root, Map.of(Fx.DOC, FxSources.DOC, Fx.DOC_STATUS, FxSources.DOC_STATUS,
                Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION, Fx.DOCS, FxSources.DOCS));

        GenerationResult result = StateGraphCodegen.generate(request(root, List.of()));

        Path vocabulary = SourceFiles.source(Folder.GENERATED.in(project), Fx.DOCS_GRAPH).toAbsolutePath();
        assertTrue(result.generatedSources().contains(vocabulary), result::toString);
        List<Path> naming = new ArrayList<>();
        try (Stream<Path> written = Files.walk(project)) {
            for (Path file : written.filter(Files::isRegularFile).filter((Path path) -> !path.startsWith(root))
                    .toList()) {
                if (Files.readString(file, StandardCharsets.UTF_8).contains(Refusal.class.getSimpleName())) {
                    naming.add(file.toAbsolutePath());
                }
            }
        }
        assertEquals(List.of(vocabulary), naming);
        assertFalse(Files.readString(result.annotationManifest(), StandardCharsets.UTF_8).isEmpty());
    }

    /** A request over the sources under {@code root}, with {@code extra} after the test classpath. */
    private GenerationRequest request(Path root, List<Path> extra) {
        List<Path> classpath = new ArrayList<>(SourceFiles.classpath());
        classpath.addAll(extra);
        return Requests.of(project, List.of(root), classpath, Fx.COMPILATION);
    }
}
