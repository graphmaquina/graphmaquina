package io.github.graphmaquina.codegen.output;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.annotation.internal.GeneratedCompanion;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.OutputFile;
import io.github.graphmaquina.codegen.fixture.Unnamed;
import io.github.graphmaquina.codegen.manifest.CompileManifest;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.manifest.OwnedOutputs;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.name.RelativePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.ProducerJars;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.codegen.source.SymbolicLinks;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Verifies that {@link CompilationOutputs} tells the files that really stand under an output root of a build from the
 * ones a link, a missing directory or a name without its package only seems to place there: it removes none of the
 * latter, and seals no inventory that would hand one to the next preparation.
 */
class OutputRootsTest {

    private static final RelativePath DOCS_CLASS = Unnamed.DOCS.topLevelBinaryName().classFile();
    private static final RelativePath DOCS_COMPANION_SOURCE = new RelativePath("Docs_.java");
    private static final TypeName DOCS_RUNTIME = new TypeName("fx.DocsRuntime");
    private static final TypeName OLD_RUNTIME = new TypeName("fx.OldRuntime");
    private static final String GENERATED = "// generated\n";

    @TempDir
    Path directory;

    private GenerationRequest request;

    @BeforeEach
    void createRoots() throws IOException {
        request = new GenerationRequest(directory, List.of(Folder.ORIGINALS.in(directory)), List.of(),
                Files.createDirectory(Folder.GENERATED.in(directory)),
                Files.createDirectory(Folder.PROCESSOR.in(directory)),
                Files.createDirectory(Folder.CLASSES.in(directory)), Files.createDirectory(Folder.WORK.in(directory)),
                Fx.COMPILATION);
        ExportIndex local = index();
        ManifestCodec.writeCompile(OutputFile.ANNOTATION_MANIFEST.in(request.workDirectory()),
                new CompileManifest(2, ToolVersion.current(), local, List.of(),
                OutputFile.PROCESSOR_INVENTORY.in(request.workDirectory()),
                List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE)));
    }

    /**
     * A symbolic link inside the processor's source output that leads out of it would take a source of the sealed
     * inventory to a file of the application: the preparation is refused before it changes any output.
     */
    @Test
    void refusesASourceThatASymbolicLinkTakesOutOfTheProcessorOutput() throws IOException {
        Path outside = Files.createDirectory(Folder.OUTSIDE.in(directory));
        Path application = Files.writeString(DOCS_COMPANION_SOURCE.under(outside), "// the application's\n");
        SymbolicLinks.create(request.processorSourcesOutput().resolve(SymbolicLinks.LINK), outside);
        sealSources(new RelativePath("link/Docs_.java"));
        Path kept = Files.write(DOCS_CLASS.under(request.classesOutput()), new byte[] {1});
        ManifestCodec.writeOwned(OutputFile.PENDING_OWNED_OUTPUTS.in(request.workDirectory()),
                new OwnedOutputs(2, List.of(), List.of(DOCS_CLASS), List.of(), List.of()));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.prepare(request));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertEquals("the inventory owned-outputs.json claims 'link/Docs_.java', which a symbolic link takes out of "
                + request.processorSourcesOutput(), failure.getMessage());
        assertEquals("// the application's\n", Files.readString(application));
        assertTrue(Files.exists(kept));
    }

    /** A hard link is another name of the same file, so one to a source of the generation is that source and stays. */
    @Test
    void keepsAHardLinkToASourceOfTheGeneration() throws IOException {
        Path generated = Fx.DOCS_GRAPH_SOURCE.under(request.sourcesOutput());
        Files.createDirectory(generated.getParent());
        Files.writeString(generated, GENERATED);
        Path linked = Fx.DOCS_GRAPH_SOURCE.under(request.processorSourcesOutput());
        Files.createDirectory(linked.getParent());
        Path link = Files.createLink(linked, generated);
        Path stale = Files.writeString(UnitFiles.COMPANION_SOURCE.under(request.processorSourcesOutput()),
                companion(Fx.DOCS_COMPANION));
        sealSources(Fx.DOCS_GRAPH_SOURCE, UnitFiles.COMPANION_SOURCE);

        CompilationOutputs.prepare(request);

        assertEquals(GENERATED, Files.readString(link));
        assertEquals(GENERATED, Files.readString(generated));
        assertFalse(Files.exists(stale));
    }

    /**
     * A build that moves the processor's source output without a clean leaves inventories that list files of the
     * previous one. A file of the new one at a listed path, which does not carry the mark of a companion, is somebody
     * else's and stays, whether the sealed inventory lists it or an interrupted compilation says that the processor
     * generated its type.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void keepsAFileOfAMovedProcessorOutputThatIsNoCompanion(boolean interrupted) throws IOException {
        Files.createDirectory(request.processorSourcesOutput().resolve(Fx.DIRECTORY));
        Path manual = Files.writeString(SourceFiles.source(request.processorSourcesOutput(), DOCS_RUNTIME),
                UnitFiles.BY_HAND);
        Path companion = Files.writeString(SourceFiles.source(request.processorSourcesOutput(), OLD_RUNTIME),
                companion(OLD_RUNTIME));
        if (interrupted) {
            ManifestCodec.writeOwned(OutputFile.PENDING_OWNED_OUTPUTS.in(request.workDirectory()),
                    new OwnedOutputs(2, List.of(), List.of(), List.of(), List.of()));
            ManifestCodec.writeProcessorInventory(OutputFile.PROCESSOR_INVENTORY.in(request.workDirectory()),
                    List.of(DOCS_RUNTIME, OLD_RUNTIME));
        } else {
            sealSources(new RelativePath("fx/DocsRuntime.java"), new RelativePath("fx/OldRuntime.java"));
        }

        CompilationOutputs.prepare(request);

        assertEquals(UnitFiles.BY_HAND, Files.readString(manual));
        assertFalse(Files.exists(companion));
    }

    /**
     * A name without its package gives a source at the root of the volume, which no processor writes: nothing is
     * sealed or published, so no later preparation takes that file for one of the build.
     */
    @Test
    void refusesToSealASourceOutsideTheProcessorOutput() throws IOException {
        CompilationOutputs.prepare(request);
        assertTrue(SourceFiles.compileStrict(SourceFiles.write(request.sourcesOutput(), Map.of(UnitFiles.CARRIER, """
                package io.github.graphmaquina.generated.bootstrap;
                final class GraphCompilation0123456789abcdef { }
                """)), request.classesOutput()).success());
        ProducerJars.published(request.classesOutput(), OutputFile.PENDING_INDEX, index());
        ManifestCodec.writeProcessorInventory(OutputFile.PROCESSOR_INVENTORY.in(request.workDirectory()),
                List.of(Fx.DOCS_COMPANION, new TypeName(".Docs_")));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.complete(request));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertEquals("the inventory owned-outputs.json claims '/Docs_.java', which is not a file under "
                + request.processorSourcesOutput(), failure.getMessage());
        assertFalse(Files.exists(OutputFile.OWNED_OUTPUTS.in(request.workDirectory())));
        assertFalse(Files.exists(OutputFile.PUBLISHED_INDEX.in(request.classesOutput())));
        assertTrue(Files.isRegularFile(UnitFiles.CARRIER_CLASS.under(request.classesOutput())));
    }

    /** No file can stand where its directory or the root is missing, and the root of a volume is in no directory. */
    @Test
    void aFileStandsUnderARootOnlyInADirectoryThatExistsThere() throws IOException {
        Path classes = request.classesOutput();
        Path missing = classes.resolve("missing");
        Path volume = classes.toAbsolutePath().getRoot();

        assertTrue(CompilationOutputs.standsUnder(DOCS_CLASS.under(classes), classes));
        assertFalse(CompilationOutputs.standsUnder(DOCS_CLASS.under(missing), classes));
        assertFalse(CompilationOutputs.standsUnder(DOCS_CLASS.under(classes), missing));
        assertFalse(CompilationOutputs.standsUnder(volume, volume));
    }

    /** javac writes the companions in the encoding of the compilation, and so are they read. */
    @Test
    void retiresACompanionWrittenInTheEncodingOfTheCompilation() throws IOException {
        GenerationRequest encoded = new GenerationRequest(request.projectDirectory(), request.sources(),
                request.classpath(), request.sourcesOutput(), request.processorSourcesOutput(),
                request.classesOutput(), request.workDirectory(), request.compilationId(), request.release(),
                StandardCharsets.UTF_16);
        Path companion = Files.writeString(DOCS_COMPANION_SOURCE.under(encoded.processorSourcesOutput()),
                companion(Fx.DOCS_COMPANION), StandardCharsets.UTF_16);
        sealSources(DOCS_COMPANION_SOURCE);

        CompilationOutputs.prepare(encoded);

        assertFalse(Files.exists(companion));
    }

    /** The source of the companion {@code type}, of package {@code fx}, with the mark the processor writes in it. */
    static String companion(TypeName type) {
        return "package fx;\n@" + GeneratedCompanion.class.getName() + "\npublic final class "
                + type.simpleName() + " { }\n";
    }

    /** Seals an inventory whose sources, the processor's, are {@code sources}. */
    private void sealSources(RelativePath... sources) throws IOException {
        ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(request.workDirectory()),
                new OwnedOutputs(2, List.of(sources), List.of(), List.of(),
                List.of()));
    }

    /** The index of a compilation that declares no machine and no symbol. */
    private static ExportIndex index() {
        return new ExportIndex(2, ToolVersion.current(), Fx.COMPILATION,
                new GenerationModel(List.of(), List.of()), List.of());
    }
}
