package io.github.graphmaquina.codegen.output;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.annotation.internal.GeneratedCompanion;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.manifest.CompileManifest;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.manifest.OwnedOutputs;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.RelativePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.codegen.source.SymbolicLinks;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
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

    private static final String CARRIER = "io.github.graphmaquina.generated.bootstrap.GraphCompilation0123456789abcdef";
    private static final String INVENTORY = "owned-outputs.json";
    private static final String PENDING_INVENTORY = "owned-outputs.pending.json";

    @TempDir
    Path directory;

    private GenerationRequest request;

    @BeforeEach
    void createRoots() throws IOException {
        request = new GenerationRequest(directory, List.of(directory.resolve("originals")), List.of(),
                Files.createDirectory(directory.resolve("generated")),
                Files.createDirectory(directory.resolve("processor")),
                Files.createDirectory(directory.resolve("classes")), Files.createDirectory(directory.resolve("work")),
                new CompilationId("fx:test:main"));
        ExportIndex local = index();
        ManifestCodec.writeCompile(request.workDirectory().resolve("annotation-manifest.json"),
                new CompileManifest(2, ToolVersion.current(), local, List.of(),
                request.workDirectory().resolve("processor-inventory.json"),
                List.of(new RelativePath(CARRIER.replace('.', '/') + ".java"), new RelativePath("fx/DocsGraph.java"))));
    }

    /**
     * A symbolic link inside the processor's source output that leads out of it would take a source of the sealed
     * inventory to a file of the application: the preparation is refused before it changes any output.
     */
    @Test
    void refusesASourceThatASymbolicLinkTakesOutOfTheProcessorOutput() throws IOException {
        Path outside = Files.createDirectory(directory.resolve("outside"));
        Path application = Files.writeString(outside.resolve("Docs_.java"), "// the application's\n");
        SymbolicLinks.create(request.processorSourcesOutput().resolve("link"), outside);
        sealSources("link/Docs_.java");
        Path kept = Files.write(request.classesOutput().resolve("Docs.class"), new byte[] {1});
        ManifestCodec.writeOwned(request.workDirectory().resolve(PENDING_INVENTORY),
                new OwnedOutputs(2, List.of(), List.of(new RelativePath("Docs.class")), List.of(), List.of()));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.prepare(request));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertEquals("the inventory " + INVENTORY + " claims 'link/Docs_.java', which a symbolic link takes out of "
                + request.processorSourcesOutput(), failure.getMessage());
        assertEquals("// the application's\n", Files.readString(application));
        assertTrue(Files.exists(kept));
    }

    /** A hard link is another name of the same file, so one to a source of the generation is that source and stays. */
    @Test
    void keepsAHardLinkToASourceOfTheGeneration() throws IOException {
        Path generated = Files.createDirectory(request.sourcesOutput().resolve("fx")).resolve("DocsGraph.java");
        Files.writeString(generated, "// generated\n");
        Path processor = Files.createDirectory(request.processorSourcesOutput().resolve("fx"));
        Path link = Files.createLink(processor.resolve("DocsGraph.java"), generated);
        Path stale = Files.writeString(processor.resolve("Docs_.java"), companion("Docs_"));
        sealSources("fx/DocsGraph.java", "fx/Docs_.java");

        CompilationOutputs.prepare(request);

        assertEquals("// generated\n", Files.readString(link));
        assertEquals("// generated\n", Files.readString(generated));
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
        Path packageDirectory = Files.createDirectory(request.processorSourcesOutput().resolve("fx"));
        Path manual = Files.writeString(packageDirectory.resolve("DocsRuntime.java"), "// written by hand\n");
        Path companion = Files.writeString(packageDirectory.resolve("OldRuntime.java"), companion("OldRuntime"));
        if (interrupted) {
            ManifestCodec.writeOwned(request.workDirectory().resolve(PENDING_INVENTORY),
                    new OwnedOutputs(2, List.of(), List.of(), List.of(), List.of()));
            ManifestCodec.writeProcessorInventory(request.workDirectory().resolve("processor-inventory.json"),
                    List.of(new TypeName("fx.DocsRuntime"), new TypeName("fx.OldRuntime")));
        } else {
            sealSources("fx/DocsRuntime.java", "fx/OldRuntime.java");
        }

        CompilationOutputs.prepare(request);

        assertEquals("// written by hand\n", Files.readString(manual));
        assertFalse(Files.exists(companion));
    }

    /**
     * A name without its package gives a source at the root of the volume, which no processor writes: nothing is
     * sealed or published, so no later preparation takes that file for one of the build.
     */
    @Test
    void refusesToSealASourceOutsideTheProcessorOutput() throws IOException {
        CompilationOutputs.prepare(request);
        assertTrue(SourceFiles.compileStrict(SourceFiles.write(request.sourcesOutput(), Map.of(CARRIER, """
                package io.github.graphmaquina.generated.bootstrap;
                final class GraphCompilation0123456789abcdef { }
                """)), request.classesOutput()).success());
        Path metadata = Files.createDirectories(request.classesOutput().resolve("META-INF/graphmaquina"));
        ManifestCodec.writeExports(metadata.resolve("pending-exports.json"), index());
        ManifestCodec.writeProcessorInventory(request.workDirectory().resolve("processor-inventory.json"),
                List.of(new TypeName("fx.Docs_"), new TypeName(".Docs_")));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.complete(request));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertEquals("the inventory " + INVENTORY + " claims '/Docs_.java', which is not a file under "
                + request.processorSourcesOutput(), failure.getMessage());
        assertFalse(Files.exists(request.workDirectory().resolve(INVENTORY)));
        assertFalse(Files.exists(metadata.resolve("exports.json")));
        assertTrue(Files.isRegularFile(request.classesOutput().resolve(CARRIER.replace('.', '/') + ".class")));
    }

    /** No file can stand where its directory or the root is missing, and the root of a volume is in no directory. */
    @Test
    void aFileStandsUnderARootOnlyInADirectoryThatExistsThere() throws IOException {
        Path classes = request.classesOutput();
        Path missing = classes.resolve("missing");
        Path volume = classes.toAbsolutePath().getRoot();

        assertTrue(CompilationOutputs.standsUnder(classes.resolve("Docs.class"), classes));
        assertFalse(CompilationOutputs.standsUnder(missing.resolve("Docs.class"), classes));
        assertFalse(CompilationOutputs.standsUnder(classes.resolve("Docs.class"), missing));
        assertFalse(CompilationOutputs.standsUnder(volume, volume));
    }

    /** javac writes the companions in the encoding of the compilation, and so are they read. */
    @Test
    void retiresACompanionWrittenInTheEncodingOfTheCompilation() throws IOException {
        GenerationRequest encoded = new GenerationRequest(request.projectDirectory(), request.sources(),
                request.classpath(), request.sourcesOutput(), request.processorSourcesOutput(),
                request.classesOutput(), request.workDirectory(), request.compilationId(), request.release(),
                StandardCharsets.UTF_16);
        Path companion = Files.writeString(encoded.processorSourcesOutput().resolve("Docs_.java"),
                companion("Docs_"), StandardCharsets.UTF_16);
        sealSources("Docs_.java");

        CompilationOutputs.prepare(encoded);

        assertFalse(Files.exists(companion));
    }

    /** The source of a companion {@code fx.<simpleName>}, with the mark the annotation processor writes in it. */
    static String companion(String simpleName) {
        return "package fx;\n@" + GeneratedCompanion.class.getName() + "\npublic final class " + simpleName + " { }\n";
    }

    /** Seals an inventory whose sources, the processor's, are {@code sources}. */
    private void sealSources(String... sources) throws IOException {
        ManifestCodec.writeOwned(request.workDirectory().resolve(INVENTORY),
                new OwnedOutputs(2, Stream.of(sources).map(RelativePath::new).toList(), List.of(), List.of(),
                List.of()));
    }

    /** The index of a compilation that declares no machine and no symbol. */
    private static ExportIndex index() {
        return new ExportIndex(2, ToolVersion.current(), new CompilationId("fx:test:main"),
                new GenerationModel(List.of(), List.of()), List.of());
    }
}
