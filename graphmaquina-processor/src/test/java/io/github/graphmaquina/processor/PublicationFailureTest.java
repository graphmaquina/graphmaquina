package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.manifest.CompileManifest;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The two files the processor publishes once a compilation is verified, the pending index and the inventory of what
 * it generated, where the place of one cannot be written or does not exist yet.
 */
class PublicationFailureTest {

    /** Without its index a compilation publishes nothing: the build fails, and no inventory says otherwise. */
    @Test
    void anIndexThatCannotBeWrittenFailsTheCompilationAndLeavesNoInventory() throws IOException {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        Files.createDirectories(prepared.request().classesOutput());
        Files.writeString(prepared.request().classesOutput().resolve("META-INF"), "a file, not a directory");

        Compilation.Result result = Compilation.compileWithoutLifecycle(prepared, List.of());

        assertFalse(result.success(), result.describe());
        assertEquals(1, result.errors().size(), result.describe());
        assertTrue(result.errors().get(0).startsWith("[" + DiagnosticCode.SG599
                + "] could not write META-INF/graphmaquina/pending-exports.json: "), result.describe());
        assertFalse(Files.exists(inventory(prepared)), result.describe());
    }

    @Test
    void anInventoryThatCannotBeWrittenFailsTheCompilation() throws IOException {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        Path inventory = Files.createDirectories(inventory(prepared));

        Compilation.Result result = Compilation.compileWithoutLifecycle(prepared, List.of());

        assertFalse(result.success(), result.describe());
        assertEquals(1, result.errors().size(), result.describe());
        assertTrue(result.errors().get(0).startsWith("[" + DiagnosticCode.SG599
                + "] could not write the processor inventory " + inventory + ": "), result.describe());
    }

    /** The manifest may place the inventory in a directory nothing has created yet. */
    @Test
    void theInventoryIsWrittenInADirectoryThatDoesNotExistYet() throws IOException {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.minimal());
        Path elsewhere = Compilation.temporaryDirectory().resolve("reports").resolve("processor.json");
        Path file = prepared.generation().annotationManifest();
        CompileManifest manifest = ManifestCodec.readCompile(file);
        ManifestCodec.writeCompile(file, new CompileManifest(manifest.schemaVersion(), manifest.toolVersion(),
                manifest.local(), manifest.dependencies(), elsewhere, manifest.ownedSources()));

        Compilation.Result result = Compilation.compileWithoutLifecycle(prepared, List.of());

        assertAll(() -> assertTrue(result.success(), result.describe()),
                () -> assertEquals(List.of(new TypeName("fx.DocsRuntime")),
                ManifestCodec.readProcessorInventory(elsewhere)));
    }

    /** Where the manifest of {@code prepared} places the inventory. */
    private static Path inventory(Compilation.Prepared prepared) throws IOException {
        return ManifestCodec.readCompile(prepared.generation().annotationManifest()).processorInventory();
    }
}
