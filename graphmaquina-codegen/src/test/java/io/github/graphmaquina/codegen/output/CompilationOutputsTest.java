package io.github.graphmaquina.codegen.output;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.OutputFile;
import io.github.graphmaquina.codegen.manifest.CompileManifest;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.manifest.OwnedOutputs;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.name.RelativePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.codegen.source.SourceFiles.JavacOption;
import io.github.graphmaquina.codegen.source.SymbolicLinks;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.ThrowingConsumer;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Verifies the lifecycle a build runs around javac: what {@code prepare} retires before the compiler starts and
 * what {@code complete} seals once it succeeded.
 *
 * <p>Every root is a temporary directory of its own, so nothing here can pass because two outputs happen to
 * share a parent. The inventory decides what may be deleted: a class file that no inventory lists survives
 * {@code prepare} byte for byte, unless an interrupted cycle left it and it was compiled from one of the units the
 * inventories, the manifest or the processor inventory name. A class file whose name merely starts like such a
 * unit's, as {@code fx/DocsGraph$Manual.class} of a top-level class beside {@code fx.DocsGraph}, was not.</p>
 */
class CompilationOutputsTest {

    /** What another annotation processor writes for {@link UnitFiles#OTHER}. */
    private static final String OTHER_TEXT = "package fx;\npublic final class Other_ { }\n";

    @TempDir
    Path project;

    @TempDir
    Path sourcesOutput;

    @TempDir
    Path processorSourcesOutput;

    @TempDir
    Path classesOutput;

    @TempDir
    Path workDirectory;

    /**
     * Deletes the symbolic links a test left in its roots. Several lead from one root into another, and JUnit warns
     * about a link that leads out of the directory it is deleting, depending on which root it deletes first.
     */
    @AfterEach
    void deleteSymbolicLinks() throws IOException {
        for (Path root : List.of(project, sourcesOutput, processorSourcesOutput, classesOutput, workDirectory)) {
            try (Stream<Path> paths = Files.walk(root)) {
                for (Path link : paths.filter(Files::isSymbolicLink).toList()) {
                    Files.delete(link);
                }
            }
        }
    }

    /** An inventory of the outputs: the one a finished cycle sealed, or the one an unfinished cycle left. */
    @RequiredArgsConstructor
    private enum Inventory {
        SEALED(OutputFile.OWNED_OUTPUTS), PENDING(OutputFile.PENDING_OWNED_OUTPUTS);

        private final OutputFile file;
    }

    @ParameterizedTest
    @EnumSource
    void refusesInventoriesOfAnotherSchemaBeforeChangingAnyOutput(Inventory refused) throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));
        Path inventory = refused.file.in(workDirectory);
        ManifestCodec.writeOwned(inventory, new OwnedOutputs(99, List.of(UnitFiles.OLD_SOURCE),
                List.of(UnitFiles.OLD_CLASS), List.of(OutputFile.PUBLISHED_INDEX.path()), List.of()));
        Map<Path, byte[]> original = new LinkedHashMap<>();
        original.put(inventory, Files.readAllBytes(inventory));
        original.put(OutputFile.ANNOTATION_MANIFEST.in(workDirectory),
                Files.readAllBytes(OutputFile.ANNOTATION_MANIFEST.in(workDirectory)));
        for (Path file : List.of(UnitFiles.OLD_SOURCE.under(processorSourcesOutput),
                UnitFiles.OLD_CLASS.under(classesOutput), UnitFiles.MANUAL_CLASS.under(classesOutput),
                OutputFile.PUBLISHED_INDEX.in(classesOutput), OutputFile.PENDING_INDEX.in(classesOutput))) {
            byte[] bytes = ("unchanged " + file.getFileName()).getBytes(StandardCharsets.UTF_8);
            write(file, bytes);
            original.put(file, bytes);
        }
        List<String> workFiles = sorted(names(workDirectory));

        CodegenException failure = assertThrows(CodegenException.class, () -> CompilationOutputs.prepare(request()));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("unsupported schemaVersion 99 in " + inventory + "; expected 2", failure.getMessage());
        for (Map.Entry<Path, byte[]> entry : original.entrySet()) {
            assertArrayEquals(entry.getValue(), Files.readAllBytes(entry.getKey()), entry.getKey().toString());
        }
        assertEquals(workFiles, sorted(names(workDirectory)));
    }

    /** Current-schema inventories retire owned files while preserving every unlisted user file. */
    @Test
    void retiresTheOutputsTheInventoryListsAndLeavesEveryOtherFileAlone() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));
        List<RelativePath> retired = List.of(new RelativePath("fx/OldGraph$Transition.class"),
                new RelativePath("fx/OldGraph$Transitions.class"), new RelativePath("fx/OldGraph$Policy.class"),
                new RelativePath("fx/OldGraph$Policies.class"));
        ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(workDirectory),
                new OwnedOutputs(2, List.of(UnitFiles.COMPANION_SOURCE), retired,
                List.of(OutputFile.PUBLISHED_INDEX.path()), List.of()));
        byte[] manualBytes = {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 65};
        Path manualClass = write(classesOutput.resolve("fx/MachineGraph$Manual.class"), manualBytes);
        Path userClass = write(classesOutput.resolve("fx/Order.class"), manualBytes);
        for (RelativePath binary : retired) {
            write(binary.under(classesOutput), manualBytes);
        }
        write(OutputFile.PUBLISHED_INDEX.in(classesOutput), "{}".getBytes(StandardCharsets.UTF_8));
        write(OutputFile.PENDING_INDEX.in(classesOutput), "{}".getBytes(StandardCharsets.UTF_8));
        write(UnitFiles.COMPANION_SOURCE.under(processorSourcesOutput),
                OutputRootsTest.companion(Fx.DOCS_COMPANION).getBytes(StandardCharsets.UTF_8));

        CompilationOutputs.prepare(request());

        assertFalse(Files.exists(OutputFile.PUBLISHED_INDEX.in(classesOutput)));
        assertFalse(Files.exists(OutputFile.PENDING_INDEX.in(classesOutput)));
        assertFalse(Files.exists(Folder.METADATA.in(classesOutput).getParent()));
        assertFalse(Files.exists(classesOutput.resolve("fx/OldGraph$Transition.class")));
        assertFalse(Files.exists(classesOutput.resolve("fx/OldGraph$Transitions.class")));
        assertFalse(Files.exists(classesOutput.resolve("fx/OldGraph$Policy.class")));
        assertFalse(Files.exists(classesOutput.resolve("fx/OldGraph$Policies.class")));
        assertFalse(Files.exists(UnitFiles.COMPANION_SOURCE.under(processorSourcesOutput)));
        assertArrayEquals(manualBytes, Files.readAllBytes(manualClass));
        assertArrayEquals(manualBytes, Files.readAllBytes(userClass));
    }

    @Test
    void recordsWhatItIsAboutToRetireBeforeItDeletesAnything() throws IOException {
        RelativePath priorCarrier = new RelativePath(
                "io/github/graphmaquina/generated/bootstrap/GraphCompilation_fedcba9876543210.class");
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(workDirectory), new OwnedOutputs(2,
                List.of(UnitFiles.COMPANION_SOURCE), List.of(UnitFiles.OLD_CLASS),
                List.of(OutputFile.PUBLISHED_INDEX.path()),
                List.of(priorCarrier)));

        CompilationOutputs.prepare(request());

        OwnedOutputs pending = ManifestCodec.readOwned(OutputFile.PENDING_OWNED_OUTPUTS.in(workDirectory));
        assertEquals(List.of(Fx.DOCS_GRAPH_SOURCE, UnitFiles.COMPANION_SOURCE,
                UnitFiles.CARRIER_SOURCE), pending.sources());
        assertEquals(List.of(UnitFiles.OLD_CLASS), pending.binaries());
        assertEquals(List.of(OutputFile.PUBLISHED_INDEX.path()), pending.resources());
        assertEquals(List.of(priorCarrier),
                pending.excludedBinaries());
    }

    /**
     * The pending inventory is the evidence an interrupted cycle leaves, so it is replaced whole, never rewritten
     * where it lies: a second link to the previous file still reads what that file said before.
     */
    @Test
    void replacesThePendingInventoryInsteadOfRewritingItInPlace() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        Path pending = OutputFile.PENDING_OWNED_OUTPUTS.in(workDirectory);
        ManifestCodec.writeOwned(pending, new OwnedOutputs(2, List.of(UnitFiles.CARRIER_SOURCE), List.of(),
                List.of(), List.of()));
        byte[] interrupted = Files.readAllBytes(pending);
        Path snapshot = Files.createLink(workDirectory.resolve(UnitFiles.SNAPSHOT), pending);

        CompilationOutputs.prepare(request());

        assertArrayEquals(interrupted, Files.readAllBytes(snapshot));
        assertEquals(List.of(Fx.DOCS_GRAPH_SOURCE, UnitFiles.CARRIER_SOURCE),
                ManifestCodec.readOwned(pending).sources());
    }

    /** A truncated pending inventory names itself, so the user knows which file stands in the way. */
    @Test
    void namesAPendingInventoryThatIsNotWellFormedJson() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));
        Path pending = OutputFile.PENDING_OWNED_OUTPUTS.in(workDirectory);
        Files.writeString(pending, "{\n  \"schemaVersion\": 2,\n  \"sources\": [\n", StandardCharsets.UTF_8);

        CodegenException failure = assertThrows(CodegenException.class, () -> CompilationOutputs.prepare(request()));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertTrue(failure.getMessage().startsWith("malformed JSON in " + pending + ": "), failure.getMessage());
    }

    @Test
    void refusesToPrepareACompilationTheGeneratorNeverDescribed() {
        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.prepare(request()));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertTrue(failure.getMessage().contains("annotation-manifest.json"), failure.getMessage());
    }

    /**
     * An entry that leads up out of its root, or that has a root of its own, as {@code /outside.class} has here and
     * {@code \outside.class} or {@code C:outside.class} would have on Windows, is refused with {@code SG603}.
     */
    @ParameterizedTest
    @ValueSource(strings = {"../outside.class", "/outside.class"})
    void refusesAnInventoryPathThatEscapesItsRoot(String entry) throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));
        ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(workDirectory),
                new OwnedOutputs(2, List.of(), List.of(new RelativePath(entry)), List.of(), List.of()));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.prepare(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains(entry), failure.getMessage());
    }

    /**
     * A blank entry resolves to the output root itself, so accepting one would hand the whole class output to
     * the step that deletes what the previous cycle owned.
     */
    @Test
    void refusesABlankInventoryPath() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));
        ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(workDirectory),
                new OwnedOutputs(2, List.of(), List.of(new RelativePath("")), List.of(), List.of()));
        Path kept = write(UnitFiles.MANUAL_CLASS.under(classesOutput), new byte[] {1});

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.prepare(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("claims ''"), failure.getMessage());
        assertTrue(Files.exists(kept), failure.getMessage());
    }

    @Test
    void refusesInventoryPathsThatNormalizeToTheOutputRoot() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));
        Path kept = write(UnitFiles.MANUAL_CLASS.under(classesOutput), new byte[] {1});
        for (String entry : List.of(".", "fx/..")) {
            ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(workDirectory),
                    new OwnedOutputs(2, List.of(), List.of(new RelativePath(entry)), List.of(), List.of()));
            CodegenException failure = assertThrows(CodegenException.class,
                    () -> CompilationOutputs.prepare(request()));
            assertEquals(DiagnosticCode.SG603, failure.code());
            assertTrue(Files.exists(kept));
        }
    }

    /**
     * An entry no path can spell, such as one holding the NUL character, is refused like an entry outside its root,
     * with {@code SG603} naming it, in the sealed and in the pending inventory, before any output is changed.
     */
    @ParameterizedTest
    @EnumSource
    void refusesAnInventoryPathThatNoPathCanSpell(Inventory inventory) throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));
        ManifestCodec.writeOwned(inventory.file.in(workDirectory),
                new OwnedOutputs(2, List.of(new RelativePath("fx/Old_\u0000.java")), List.of(), List.of(), List.of()));
        Path kept = write(OutputFile.PUBLISHED_INDEX.in(classesOutput), new byte[] {1});

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.prepare(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("fx/Old_"), failure.getMessage());
        assertTrue(Files.exists(kept));
    }

    /** A list of paths, of an inventory or, the last one, of the manifest, by what a refusal calls its files. */
    @RequiredArgsConstructor
    private enum PathList {
        SOURCES("source file"), BINARIES("class file"), EXCLUDED_BINARIES(BINARIES.kindText),
        OWNED_SOURCES("Java source");

        private final String kindText;
    }

    /** A file, one of its lists, and an entry there that is not the kind of file the list holds. */
    static Stream<Arguments> misplacedEntries() {
        String withoutExtension = "x";
        return Stream.of(
                Arguments.of(OutputFile.OWNED_OUTPUTS, PathList.BINARIES, "fx"),
                Arguments.of(OutputFile.OWNED_OUTPUTS, PathList.EXCLUDED_BINARIES, "a"),
                Arguments.of(OutputFile.OWNED_OUTPUTS, PathList.SOURCES, withoutExtension),
                Arguments.of(OutputFile.PENDING_OWNED_OUTPUTS, PathList.BINARIES, "fx/.class"),
                Arguments.of(OutputFile.ANNOTATION_MANIFEST, PathList.OWNED_SOURCES, withoutExtension));
    }

    /**
     * After an interrupted cycle, an inventory entry that is not the kind of file its list holds, a binary or an
     * excluded binary that is no class file or a source that is no Java source, is refused with {@code SG603} naming
     * the inventory and the entry, before the pending inventory is rewritten: the next preparation refuses it again,
     * rather than failing on what this one wrote. So is an owned source of the manifest that is no Java source, with
     * {@code SG602} naming the manifest.
     */
    @ParameterizedTest
    @MethodSource("misplacedEntries")
    void refusesAnEntryThatIsNotTheKindOfFileItsListHolds(OutputFile file, PathList list, String entry)
            throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));
        Path manifest = OutputFile.ANNOTATION_MANIFEST.in(workDirectory);
        Path pending = OutputFile.PENDING_OWNED_OUTPUTS.in(workDirectory);
        writeTheInterruptedCycle(file, inventory(list, new RelativePath(entry)), entry);
        byte[] interrupted = Files.readAllBytes(pending);

        Exception failure = assertThrows(Exception.class, () -> CompilationOutputs.prepare(request()));

        assertArrayEquals(interrupted, Files.readAllBytes(pending), failure.toString());
        CodegenException refusal = assertInstanceOf(CodegenException.class, failure);
        if (file == OutputFile.ANNOTATION_MANIFEST) {
            assertEquals(DiagnosticCode.SG602, refusal.code());
            assertEquals("inventory path '" + entry + "' names no " + list.kindText + " in " + manifest,
                    refusal.getMessage());
        } else {
            assertEquals(DiagnosticCode.SG603, refusal.code());
            Path root = list == PathList.SOURCES ? processorSourcesOutput : classesOutput;
            assertEquals("the inventory " + file + " claims '" + entry + "', which is not a " + list.kindText
                    + " under " + root.toAbsolutePath().normalize(), refusal.getMessage());
        }
    }

    /**
     * A symbolic link inside the class output that leads outside it would take an inventory entry's file out of the
     * root, whether the entry goes through the link or through the link and back up. The entry is refused with
     * {@code SG603} before any output is changed, and the files outside survive.
     */
    @ParameterizedTest
    @ValueSource(strings = {"link/x.class", "link/../x.class"})
    void refusesAnInventoryPathThatASymbolicLinkTakesOutOfItsRoot(String entry) throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));
        Path outside = Files.createDirectories(Folder.DEEP_OUTSIDE.in(project));
        Path classFile = Path.of("x.class");
        Path throughLink = write(outside.resolve(classFile), new byte[] {1});
        Path upFromLink = write(outside.getParent().resolve(classFile), new byte[] {2});
        SymbolicLinks.create(classesOutput.resolve(SymbolicLinks.LINK), outside);
        ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(workDirectory),
                new OwnedOutputs(2, List.of(), List.of(new RelativePath(entry)), List.of(), List.of()));
        Path kept = write(OutputFile.PUBLISHED_INDEX.in(classesOutput), new byte[] {1});

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.prepare(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(Files.exists(throughLink));
        assertTrue(Files.exists(upFromLink));
        assertTrue(Files.exists(kept));
    }

    /**
     * A file that {@code prepare} removes without an entry of the sealed or pending inventory naming it, here a source
     * the processor inventory names and the published index, is left alone when a symbolic link inside its root takes
     * it out of that root.
     */
    @Test
    void leavesAFileThatASymbolicLinkInsideItsRootTakesOutOfIt() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        CompilationOutputs.prepare(request());
        Path linkedSources = Files.createDirectories(project.resolve("outside/sources"));
        Path source = write(linkedSources.resolve("Old_.java"), new byte[] {1});
        SymbolicLinks.create(processorSourcesOutput.resolve(Fx.DIRECTORY), linkedSources);
        Path linkedMeta = Files.createDirectories(project.resolve("outside/meta/graphmaquina"));
        Path index = write(linkedMeta.resolve(OutputFile.PUBLISHED_INDEX.in(linkedMeta).getFileName()), new byte[] {2});
        SymbolicLinks.create(Folder.METADATA.in(classesOutput).getParent(), linkedMeta.getParent());
        ManifestCodec.writeProcessorInventory(OutputFile.PROCESSOR_INVENTORY.in(workDirectory),
                List.of(UnitFiles.OLD));

        CompilationOutputs.prepare(request());

        assertTrue(Files.exists(source));
        assertTrue(Files.exists(index));
    }

    /**
     * After a removal, the emptied directories are pruned only while each stands under its root by its real path: a
     * directory reached through a link that leaves the root, here a link outside that leads back into it, stays.
     */
    @Test
    void prunesNoDirectoryThatASymbolicLinkTakesOutOfItsRoot() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));
        Path inside = Files.createDirectories(classesOutput.resolve("inside"));
        Path binary = write(inside.resolve("gone.class"), new byte[] {1});
        Path outside = Files.createDirectories(Folder.OUTSIDE.in(project));
        Path back = SymbolicLinks.create(outside.resolve("back"), inside);
        SymbolicLinks.create(classesOutput.resolve("out"), outside);
        ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(workDirectory),
                new OwnedOutputs(2, List.of(), List.of(new RelativePath("out/back/gone.class")), List.of(), List.of()));

        CompilationOutputs.prepare(request());

        assertFalse(Files.exists(binary));
        assertTrue(Files.isSymbolicLink(back));
    }

    /** The two steps of a cycle, before and after javac runs. */
    @RequiredArgsConstructor
    private enum Step {
        PREPARE(CompilationOutputs::prepare), COMPLETE(CompilationOutputs::complete);

        private final ThrowingConsumer<GenerationRequest> call;
    }

    /**
     * A manifest whose processor inventory no path can spell, such as one holding the NUL character, is refused with
     * {@code SG602} naming the manifest, both by a preparation after an interrupted cycle, which reads that inventory,
     * and by the completion, before either changes an output.
     */
    @ParameterizedTest
    @EnumSource
    void refusesAManifestWhoseProcessorInventoryNoPathCanSpell(Step step) throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));
        CompilationOutputs.prepare(request());
        writeProvisionalIndex();
        Path manifest = OutputFile.ANNOTATION_MANIFEST.in(workDirectory);
        String inventory = OutputFile.PROCESSOR_INVENTORY.in(workDirectory).toString()
                .replace(OutputFile.PROCESSOR_INVENTORY.toString(), "processor-inventory\u0000.json");
        Files.writeString(manifest, Files.readString(manifest, StandardCharsets.UTF_8)
                .replace(OutputFile.PROCESSOR_INVENTORY.toString(), "processor-inventory\\u0000.json"),
                StandardCharsets.UTF_8);
        byte[] pending = Files.readAllBytes(OutputFile.PENDING_OWNED_OUTPUTS.in(workDirectory));

        Exception failure = assertThrows(Exception.class, () -> step.call.accept(request()));

        CodegenException refusal = assertInstanceOf(CodegenException.class, failure);
        assertEquals(DiagnosticCode.SG602, refusal.code());
        assertEquals("processor inventory '" + inventory + "' is not a path in " + manifest, refusal.getMessage());
        assertArrayEquals(pending, Files.readAllBytes(OutputFile.PENDING_OWNED_OUTPUTS.in(workDirectory)));
        assertTrue(Files.exists(OutputFile.PENDING_INDEX.in(classesOutput)));
    }

    @Test
    void refusesToCompleteACompilationThatWasNeverPrepared() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.complete(request()));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertTrue(failure.getMessage().contains(OutputFile.PENDING_OWNED_OUTPUTS.toString()), failure.getMessage());
    }

    @Test
    void refusesToCompleteACompilationWhoseProvisionalIndexIsMissing() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));
        CompilationOutputs.prepare(request());

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.complete(request()));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertTrue(failure.getMessage().contains("pending-exports.json"), failure.getMessage());
    }

    @Test
    void refusesToCompleteACompilationPreparedForAnotherGeneration() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE));
        CompilationOutputs.prepare(request());
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.complete(request()));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertTrue(failure.getMessage().contains("another generation"), failure.getMessage());
    }

    @Test
    void sealsTheInventoryOfWhatTheCompilationProducedAndRetiresTheCarrier() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        CompilationOutputs.prepare(request());
        compileOwnedAndManualSources();
        byte[] index = writeProvisionalIndex();
        writeProcessorInventory(List.of(Fx.DOCS_COMPANION));

        CompilationOutputs.complete(request());

        OwnedOutputs owned = ManifestCodec.readOwned(OutputFile.OWNED_OUTPUTS.in(workDirectory));
        assertEquals(List.of(UnitFiles.COMPANION_SOURCE), owned.sources());
        assertEquals(new TreeSet<>(List.of(UnitFiles.DOCS_GRAPH_CLASS,
                UnitFiles.TRANSITION_CLASS, UnitFiles.COMPANION_CLASS)),
                new TreeSet<>(owned.binaries()));
        assertEquals(List.of(OutputFile.PUBLISHED_INDEX.path()), owned.resources());
        assertEquals(List.of(UnitFiles.CARRIER_CLASS), owned.excludedBinaries());

        assertFalse(Files.exists(UnitFiles.CARRIER_CLASS.under(classesOutput)));
        assertFalse(Files.exists(classesOutput.resolve("io/github/graphmaquina")));
        assertTrue(Files.isRegularFile(UnitFiles.MANUAL_CLASS.under(classesOutput)));
        assertTrue(Files.isRegularFile(UnitFiles.NAMED_ALIKE_CLASS.under(classesOutput)));
        assertArrayEquals(index, Files.readAllBytes(OutputFile.PUBLISHED_INDEX.in(classesOutput)));
        assertFalse(Files.exists(OutputFile.PENDING_INDEX.in(classesOutput)));
        assertFalse(Files.exists(OutputFile.PENDING_OWNED_OUTPUTS.in(workDirectory)));
        assertEquals(List.of("annotation-manifest.json", "owned-outputs.json", "processor-inventory.json"),
                sorted(names(workDirectory)));
    }

    /**
     * A symbolic link inside the class output that leads outside it takes the index {@code complete} would publish,
     * which the inventory it seals lists, out of the class output: the compilation is refused with {@code SG603}
     * before any output is changed.
     */
    @Test
    void refusesToCompleteWhenASymbolicLinkTakesTheIndexOutOfTheClassOutput() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        CompilationOutputs.prepare(request());
        compileOwnedAndManualSources();
        Path outside = Files.createDirectories(Folder.OUTSIDE.in(project));
        SymbolicLinks.create(Folder.METADATA.in(classesOutput).getParent(), outside);
        byte[] index = writeProvisionalIndex();
        writeProcessorInventory(List.of(Fx.DOCS_COMPANION));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.complete(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertArrayEquals(index, Files.readAllBytes(outside.resolve("graphmaquina/pending-exports.json")));
        assertFalse(Files.exists(outside.resolve("graphmaquina/exports.json")));
        assertTrue(Files.isRegularFile(UnitFiles.CARRIER_CLASS.under(classesOutput)));
        assertTrue(Files.isRegularFile(OutputFile.PENDING_OWNED_OUTPUTS.in(workDirectory)));
    }

    @Test
    void refusesAClassOutputThatCarriesNoBinaryOfItsOwnCarrier() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        CompilationOutputs.prepare(request());
        compileOwnedAndManualSources(List.of(new JavacOption("-g:none")));
        byte[] index = writeProvisionalIndex();
        writeProcessorInventory(List.of(Fx.DOCS_COMPANION));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.complete(request()));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertTrue(failure.getMessage().contains(UnitFiles.CARRIER.value()), failure.getMessage());
        assertTrue(failure.getMessage().contains("-g:none"), failure.getMessage());
        assertFalse(Files.exists(OutputFile.PUBLISHED_INDEX.in(classesOutput)));
        assertFalse(Files.exists(OutputFile.OWNED_OUTPUTS.in(workDirectory)));
        assertTrue(Files.isRegularFile(OutputFile.PENDING_OWNED_OUTPUTS.in(workDirectory)));
        assertTrue(Files.isRegularFile(UnitFiles.CARRIER_CLASS.under(classesOutput)));
        assertTrue(Files.isRegularFile(UnitFiles.DOCS_GRAPH_CLASS.under(classesOutput)));
        assertTrue(Files.isRegularFile(UnitFiles.MANUAL_CLASS.under(classesOutput)));
        assertArrayEquals(index, Files.readAllBytes(OutputFile.PENDING_INDEX.in(classesOutput)));
    }

    /**
     * {@code -g:none} is not the only setting that leaves the {@code SourceFile} attribute out: a {@code -g:} list
     * without {@code source} does too, and the refusal names that case as well.
     */
    @Test
    void namesEveryDebugSettingThatLeavesTheSourceFileAttributeOut() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        CompilationOutputs.prepare(request());
        compileOwnedAndManualSources(List.of(new JavacOption("-g:lines,vars")));
        writeProvisionalIndex();
        writeProcessorInventory(List.of(Fx.DOCS_COMPANION));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> CompilationOutputs.complete(request()));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertTrue(failure.getMessage().contains("-g:lines,vars"), failure.getMessage());
        assertTrue(failure.getMessage().contains("-g:source"), failure.getMessage());
    }

    /**
     * A class file the interrupted cycle cannot own, here one javac left truncated, is never read: only the files
     * named after an owned unit, in that unit's package directory, can be its binaries.
     */
    @Test
    void retiresAnInterruptedCompilationWithoutReadingClassFilesItCannotOwn() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        CompilationOutputs.prepare(request());
        compileOwnedAndManualSources();
        Path unrelated = UnitFiles.MANUAL_CLASS.under(classesOutput);
        byte[] truncated = Arrays.copyOf(Files.readAllBytes(unrelated), 30);
        Files.write(unrelated, truncated);

        CompilationOutputs.prepare(request());

        assertFalse(Files.exists(UnitFiles.CARRIER_CLASS.under(classesOutput)));
        assertFalse(Files.exists(UnitFiles.DOCS_GRAPH_CLASS.under(classesOutput)));
        assertFalse(Files.exists(UnitFiles.TRANSITION_CLASS.under(classesOutput)));
        assertArrayEquals(truncated, Files.readAllBytes(unrelated));
    }

    /** A resource that merely ends in {@code .class}, as Maven may copy into the class output, is never read. */
    @Test
    void sealsTheInventoryWithoutReadingAResourceNamedLikeAClassFile() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        CompilationOutputs.prepare(request());
        compileOwnedAndManualSources();
        byte[] text = "plain text fixture\n".getBytes(StandardCharsets.UTF_8);
        Path resource = write(classesOutput.resolve("samples/legacy.class"), text);
        writeProvisionalIndex();
        writeProcessorInventory(List.of(Fx.DOCS_COMPANION));

        CompilationOutputs.complete(request());

        assertEquals(new TreeSet<>(List.of(UnitFiles.DOCS_GRAPH_CLASS,
                UnitFiles.TRANSITION_CLASS, UnitFiles.COMPANION_CLASS)),
                new TreeSet<>(ManifestCodec.readOwned(OutputFile.OWNED_OUTPUTS.in(workDirectory)).binaries()));
        assertArrayEquals(text, Files.readAllBytes(resource));
    }

    /**
     * The binaries an interrupted cycle left of the units it owned are retired, while a class file whose name merely
     * starts like an owned unit's, that of the top-level {@code fx.DocsGraph$Manual}, is read and kept.
     */
    @Test
    void retiresTheClassFilesAnInterruptedCompilationLeftBehind() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        CompilationOutputs.prepare(request());
        compileOwnedAndManualSources();
        byte[] manualBytes = Files.readAllBytes(UnitFiles.MANUAL_CLASS.under(classesOutput));
        byte[] namedAlikeBytes = Files.readAllBytes(UnitFiles.NAMED_ALIKE_CLASS.under(classesOutput));

        CompilationOutputs.prepare(request());

        assertFalse(Files.exists(UnitFiles.CARRIER_CLASS.under(classesOutput)), "the carrier of an interrupted cycle");
        assertFalse(Files.exists(classesOutput.resolve("io/github/graphmaquina")));
        assertFalse(Files.exists(UnitFiles.DOCS_GRAPH_CLASS.under(classesOutput)));
        assertFalse(Files.exists(UnitFiles.TRANSITION_CLASS.under(classesOutput)));
        assertArrayEquals(manualBytes, Files.readAllBytes(UnitFiles.MANUAL_CLASS.under(classesOutput)));
        assertArrayEquals(namedAlikeBytes, Files.readAllBytes(UnitFiles.NAMED_ALIKE_CLASS.under(classesOutput)));
    }

    /**
     * The pending inventory lists the generator's sources beside the processor's, but they stand under the
     * generated source output. After an interrupted cycle, a generation that no longer writes one of them has already
     * retired it from there itself, so a file of the same path in the processor's source output, which another
     * annotation processor may have written, is not the generator's and survives.
     */
    @Test
    void keepsAFileOfTheProcessorSourceOutputNamedLikeASourceAnInterruptedGenerationOwned() throws IOException {
        TypeName earlier = new TypeName("fx.OldRefs");
        TypeName later = new TypeName("fx.NewRefs");
        generate(request(), List.of(UnitFiles.CARRIER, earlier));
        CompilationOutputs.prepare(request());
        generate(request(), List.of(UnitFiles.CARRIER, later));
        byte[] foreign = "package fx;\nfinal class OldRefs { }\n".getBytes(StandardCharsets.UTF_8);
        Path other = write(SourceFiles.source(processorSourcesOutput, earlier), foreign);

        CompilationOutputs.prepare(request());

        assertArrayEquals(foreign, Files.readAllBytes(other));
        assertFalse(Files.exists(SourceFiles.source(sourcesOutput, earlier)));
        assertTrue(Files.isRegularFile(SourceFiles.source(sourcesOutput, later)));
    }

    /**
     * A source the sealed inventory lists is the processor's, so it is retired from the processor's source output
     * even when the generation now writes a source of the same path under its own output, which stays.
     */
    @Test
    void retiresAProcessorSourceEvenWhenTheGenerationWritesASourceOfTheSamePath() throws IOException {
        generate(request(), List.of(UnitFiles.CARRIER, Fx.DOCS_COMPANION));
        ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(workDirectory),
                new OwnedOutputs(2, List.of(UnitFiles.COMPANION_SOURCE), List.of(),
                List.of(OutputFile.PUBLISHED_INDEX.path()), List.of()));
        Path stale = write(UnitFiles.COMPANION_SOURCE.under(processorSourcesOutput),
                OutputRootsTest.companion(Fx.DOCS_COMPANION).getBytes(StandardCharsets.UTF_8));

        CompilationOutputs.prepare(request());

        assertFalse(Files.exists(stale));
        assertTrue(Files.isRegularFile(UnitFiles.COMPANION_SOURCE.under(sourcesOutput)));
    }

    /** Where the two source outputs are one directory, a source of the generation there is its own and stays. */
    @Test
    void keepsTheGeneratedSourceWhereBothSourceOutputsAreOneDirectory() throws IOException {
        GenerationRequest shared = requestWith(sourcesOutput);
        ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(workDirectory),
                new OwnedOutputs(2, List.of(UnitFiles.COMPANION_SOURCE), List.of(),
                List.of(OutputFile.PUBLISHED_INDEX.path()), List.of()));
        generate(shared, List.of(UnitFiles.CARRIER, Fx.DOCS_COMPANION));

        CompilationOutputs.prepare(shared);

        assertTrue(Files.isRegularFile(UnitFiles.COMPANION_SOURCE.under(sourcesOutput)));
    }

    /** How a second path can name one directory. */
    private enum Alias { SYMBOLIC_LINK, OTHER_CASE }

    /**
     * One directory spelled two ways is still one directory: when the processor's source output names the generated
     * source output through a symbolic link, or in another case on a volume that does not tell names apart by case, a
     * source of the generation there is its own and stays.
     */
    @ParameterizedTest
    @EnumSource
    void keepsTheGeneratedSourceWhereBothSourceOutputsAreOneDirectorySpelledTwoWays(Alias kind)
            throws IOException {
        Path alias = kind == Alias.OTHER_CASE
                ? sourcesOutput.resolveSibling(otherCase(sourcesOutput.getFileName().toString()))
                : SymbolicLinks.create(project.resolve("processor-alias"), sourcesOutput);
        assumeTrue(!alias.equals(sourcesOutput) && Files.isDirectory(alias) && Files.isSameFile(alias, sourcesOutput),
                "only a case-insensitive volume finds a directory under another case");
        GenerationRequest shared = requestWith(alias);
        ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(workDirectory),
                new OwnedOutputs(2, List.of(UnitFiles.COMPANION_SOURCE), List.of(),
                List.of(OutputFile.PUBLISHED_INDEX.path()), List.of()));
        generate(shared, List.of(UnitFiles.CARRIER, Fx.DOCS_COMPANION));

        CompilationOutputs.prepare(shared);

        assertTrue(Files.isRegularFile(UnitFiles.COMPANION_SOURCE.under(sourcesOutput)));
    }

    /**
     * A companion the processor generated for the first time in a javac run that was interrupted is in no inventory
     * of this tool, but the processor inventory that run left names it. The next preparation, which comes before
     * javac could generate it again, retires its source and its class files, nested ones included, and leaves the
     * source and the class file of a type that inventory does not name, such as one another processor wrote.
     */
    @Test
    void retiresWhatTheProcessorFirstGeneratedInAnInterruptedCompilation() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        CompilationOutputs.prepare(request());
        compileProcessorSources();
        ManifestCodec.writeProcessorInventory(OutputFile.PROCESSOR_INVENTORY.in(workDirectory),
                List.of(UnitFiles.OLD));

        CompilationOutputs.prepare(request());

        assertFalse(Files.exists(UnitFiles.OLD_SOURCE.under(processorSourcesOutput)));
        assertFalse(Files.exists(UnitFiles.OLD_CLASS.under(classesOutput)));
        assertFalse(Files.exists(UnitFiles.OLD_BUILDER_CLASS.under(classesOutput)));
        assertTrue(Files.isRegularFile(UnitFiles.OTHER_SOURCE.under(processorSourcesOutput)));
        assertTrue(Files.isRegularFile(UnitFiles.OTHER_CLASS.under(classesOutput)));
    }

    /** What a processor inventory that says nothing can be, and how to leave one in its file. */
    @RequiredArgsConstructor
    private enum UnusableInventory {
        MISSING((Path file) -> { }),
        HALF_WRITTEN((Path file) -> Files.writeString(file,
                "{\n  \"schemaVersion\": 2,\n  \"generatedTypes\": [\n    \"fx.Old_\"")),
        EXPONENT_OUT_OF_RANGE((Path file) -> Files.writeString(file,
                "{\n  \"schemaVersion\": 1e99999999999,\n  \"generatedTypes\": [\n    \"fx.Old_\"\n  ]\n}\n")),
        NUL_IN_A_NAME((Path file) -> writeProcessorInventoryNaming(file, new TypeName("fx.Old_\u0000"))),
        PATH_AS_A_NAME((Path file) -> writeProcessorInventoryNaming(file, new TypeName("../outside/Victim"))),
        EMPTY_NAME((Path file) -> writeProcessorInventoryNaming(file, new TypeName(""))),
        WINDOWS_PATH_AS_A_NAME((Path file) -> writeProcessorInventoryNaming(file, new TypeName("C:\\x")));

        private final ThrowingConsumer<Path> writing;
    }

    /**
     * Nothing says what the processor generated without a processor inventory, with one the codec refuses, such as
     * one the interrupted javac stopped writing halfway or one holding a number whose exponent is out of range, or
     * with one that names anything but a qualified or binary Java name, as the processor writes them: a name holding
     * the NUL character, which javac leaves out of every identifier it reads and no path can hold, a path, an empty
     * name or a Windows path. The preparation goes on and deletes nothing such an inventory names, not even what its
     * valid names name.
     */
    @ParameterizedTest
    @EnumSource
    void retiresNothingThatOnlyAnUnusableProcessorInventoryWouldName(UnusableInventory inventory) throws Throwable {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        CompilationOutputs.prepare(request());
        compileProcessorSources();
        inventory.writing.accept(OutputFile.PROCESSOR_INVENTORY.in(workDirectory));

        CompilationOutputs.prepare(request());

        assertTrue(Files.isRegularFile(UnitFiles.OLD_SOURCE.under(processorSourcesOutput)));
        assertTrue(Files.isRegularFile(UnitFiles.OLD_CLASS.under(classesOutput)));
        assertTrue(Files.isRegularFile(UnitFiles.OLD_BUILDER_CLASS.under(classesOutput)));
    }

    /**
     * javac leaves out of an identifier only the ignorable characters that fit in one {@code char}, so a supplementary
     * one, such as U+E0001, stays in the name of a type the processor generates. A processor inventory naming such a
     * type is used like any other: its source and its class file are retired.
     */
    @Test
    void retiresATypeWhoseNameHoldsASupplementaryCharacterJavacKeeps() throws IOException {
        TypeName companion = new TypeName("fx.Tag" + Character.toString(0xE0001) + "_");
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        CompilationOutputs.prepare(request());
        List<Path> files = SourceFiles.write(processorSourcesOutput,
                Map.of(companion, OutputRootsTest.companion(companion)));
        SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, classesOutput);
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        assertTrue(Files.isRegularFile(SourceFiles.classFile(classesOutput, companion)));
        ManifestCodec.writeProcessorInventory(OutputFile.PROCESSOR_INVENTORY.in(workDirectory),
                List.of(companion));

        CompilationOutputs.prepare(request());

        assertFalse(Files.exists(SourceFiles.source(processorSourcesOutput, companion)));
        assertFalse(Files.exists(SourceFiles.classFile(classesOutput, companion)));
    }

    /**
     * The sources the processor inventory names keep the same exception as the sealed inventory's: where both source
     * outputs are one directory, a source the generation writes there stays, even when the processor inventory an
     * interrupted cycle left names its type.
     */
    @Test
    void keepsTheGeneratedSourceThatTheProcessorInventoryOfAnInterruptedCompilationNames() throws IOException {
        GenerationRequest shared = requestWith(sourcesOutput);
        generate(shared, List.of(UnitFiles.CARRIER, Fx.DOCS_COMPANION));
        CompilationOutputs.prepare(shared);
        ManifestCodec.writeProcessorInventory(OutputFile.PROCESSOR_INVENTORY.in(workDirectory),
                List.of(Fx.DOCS_COMPANION));

        CompilationOutputs.prepare(shared);

        assertTrue(Files.isRegularFile(UnitFiles.COMPANION_SOURCE.under(sourcesOutput)));
    }

    /**
     * The processor inventory is read only after an interrupted cycle: once a cycle completed, the sealed inventory
     * says what the processor generated, so a source the processor inventory names, but the sealed inventory does
     * not, stays.
     */
    @Test
    void readsNoProcessorInventoryAfterACompletedCycle() throws IOException {
        writeManifest(List.of(UnitFiles.CARRIER_SOURCE, Fx.DOCS_GRAPH_SOURCE));
        ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(workDirectory),
                new OwnedOutputs(2, List.of(UnitFiles.COMPANION_SOURCE), List.of(),
                List.of(OutputFile.PUBLISHED_INDEX.path()), List.of()));
        ManifestCodec.writeProcessorInventory(OutputFile.PROCESSOR_INVENTORY.in(workDirectory),
                List.of(Fx.DOCS_COMPANION, UnitFiles.OTHER));
        Path other = write(UnitFiles.OTHER_SOURCE.under(processorSourcesOutput),
                OTHER_TEXT.getBytes(StandardCharsets.UTF_8));

        CompilationOutputs.prepare(request());

        assertTrue(Files.isRegularFile(other));
    }

    /** The request every test runs against: five roots that share no parent but the temporary file system. */
    private GenerationRequest request() {
        return requestWith(processorSourcesOutput);
    }

    /** The same request, with the sources of the processor under {@code processorOutput}. */
    private GenerationRequest requestWith(Path processorOutput) {
        return new GenerationRequest(project, List.of(Folder.ORIGINALS.in(project)), SourceFiles.classpath(),
                sourcesOutput, processorOutput, classesOutput, workDirectory, Fx.COMPILATION);
    }

    /** Writes the manifest of a compilation that owns {@code ownedSources}, as {@link #manifest} describes it. */
    private void writeManifest(List<RelativePath> ownedSources) throws IOException {
        ManifestCodec.writeCompile(OutputFile.ANNOTATION_MANIFEST.in(workDirectory), manifest(ownedSources));
    }

    /** A manifest describing a compilation that owns {@code ownedSources} and writes its inventory in work. */
    private CompileManifest manifest(List<RelativePath> ownedSources) {
        ExportIndex local = new ExportIndex(2, ToolVersion.current(), Fx.COMPILATION,
                new GenerationModel(List.of(), List.of()), List.of());
        return new CompileManifest(2, ToolVersion.current(), local, List.of(),
                OutputFile.PROCESSOR_INVENTORY.in(workDirectory), ownedSources);
    }

    /**
     * Publishes, as the generator does, a generation that writes a source for each of {@code types} and owns them:
     * the sources the previous generation owned are retired from the generated source output first.
     */
    private void generate(GenerationRequest request, List<TypeName> types) throws IOException {
        List<GeneratedSource> sources = new ArrayList<>();
        List<RelativePath> owned = new ArrayList<>();
        for (TypeName type : types) {
            sources.add(new GeneratedSource(type, "// " + type + "\n"));
            owned.add(RelativePath.of(SourceFiles.source(Path.of(""), type)));
        }
        GenerationOutput.publish(request, sources, manifest(owned), List.of());
    }

    /**
     * Writes into the processor's source output, as annotation processors do, {@code fx.Old_}, a companion with a
     * nested builder, and {@code fx.Other_}, and compiles both into the class output, as an interrupted javac may have.
     */
    private void compileProcessorSources() {
        List<Path> files = SourceFiles.write(processorSourcesOutput, Map.of(
                UnitFiles.OLD, """
                        package fx;
                        @io.github.graphmaquina.annotation.internal.GeneratedCompanion
                        public final class Old_ {
                            private Old_() { }
                            public static final class Builder { }
                        }
                        """,
                UnitFiles.OTHER, OTHER_TEXT));
        SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, classesOutput);
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
    }

    /** {@code name} with its first letter that has another case in that case; {@code name} itself when none has. */
    private static String otherCase(String name) {
        for (int index = 0; index < name.length(); index++) {
            char letter = name.charAt(index);
            char other = Character.isUpperCase(letter) ? Character.toLowerCase(letter) : Character.toUpperCase(letter);
            if (other != letter) {
                return name.substring(0, index) + other + name.substring(index + 1);
            }
        }
        return name;
    }

    /**
     * Compiles into the class output, as javac would, the generator's {@code fx.DocsGraph} and the carrier,
     * {@code fx.Docs_} as the annotation processor would write it, and two classes no generation owns:
     * {@code fx.Manual}, and {@code fx.DocsGraph$Manual}, a top-level class of its own file whose class file is named
     * like a nested class of {@code fx.DocsGraph}.
     */
    private void compileOwnedAndManualSources() {
        compileOwnedAndManualSources(List.of());
    }

    /** The same, under {@code options} of the build's own choosing, such as a debug setting. */
    private void compileOwnedAndManualSources(List<JavacOption> options) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(Fx.DOCS_GRAPH, """
                package fx;
                public class DocsGraph {
                    public static class Transition { }
                }
                """);
        sources.put(UnitFiles.CARRIER, """
                package io.github.graphmaquina.generated.bootstrap;
                public final class GraphCompilation0123456789abcdef {
                    private GraphCompilation0123456789abcdef() { }
                }
                """);
        sources.put(new TypeName("fx.Manual"), """
                package fx;
                public class Manual { }
                """);
        sources.put(new TypeName("fx.DocsGraph$Manual"), """
                package fx;
                public class DocsGraph$Manual { }
                """);
        List<Path> files = SourceFiles.write(Folder.ORIGINALS.in(project), sources);
        Map<TypeName, String> generated = Map.of(Fx.DOCS_COMPANION, """
                package fx;
                public class Docs_ { }
                """);
        List<Path> processorFiles = SourceFiles.write(processorSourcesOutput, generated);
        SourceFiles.Compilation compilation = SourceFiles.compileStrict(
                Stream.concat(files.stream(), processorFiles.stream()).toList(), classesOutput, options);
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
    }

    /** An inventory whose list {@code list} holds {@code entry} alone, and no other list anything. */
    private static OwnedOutputs inventory(PathList list, RelativePath entry) {
        List<RelativePath> claimed = List.of(entry);
        return new OwnedOutputs(2, list == PathList.SOURCES ? claimed : List.of(),
                list == PathList.BINARIES ? claimed : List.of(), List.of(),
                list == PathList.EXCLUDED_BINARIES ? claimed : List.of());
    }

    /**
     * Writes the state an interrupted cycle left, in which {@code file}, of the work directory, holds {@code entry}:
     * {@code inventory} as the inventory or as the pending one, or the manifest with the entry among its owned sources.
     */
    private void writeTheInterruptedCycle(OutputFile file, OwnedOutputs inventory, String entry) throws IOException {
        Path written = file.in(workDirectory);
        Path pending = OutputFile.PENDING_OWNED_OUTPUTS.in(workDirectory);
        ManifestCodec.writeOwned(pending, new OwnedOutputs(2, List.of(), List.of(), List.of(), List.of()));
        if (file == OutputFile.ANNOTATION_MANIFEST) {
            Files.writeString(written, Files.readString(written).replace("\"" + UnitFiles.CARRIER_SOURCE + "\"",
                    "\"" + UnitFiles.CARRIER_SOURCE + "\", \"" + entry + "\""));
        } else {
            ManifestCodec.writeOwned(written, inventory);
        }
    }

    /** Writes at {@code file} a processor inventory that names {@code fx.Old_} and also {@code unusable}. */
    private static void writeProcessorInventoryNaming(Path file, TypeName unusable) throws IOException {
        ManifestCodec.writeProcessorInventory(file, List.of(UnitFiles.OLD, unusable));
    }

    /** The provisional index the processor writes through the Filer, and the bytes it must be promoted with. */
    private byte[] writeProvisionalIndex() throws IOException {
        Path pending = OutputFile.PENDING_INDEX.in(classesOutput);
        Files.createDirectories(pending.getParent());
        ManifestCodec.writeExports(pending, new ExportIndex(2, ToolVersion.current(), Fx.COMPILATION,
                new GenerationModel(List.of(), List.of()), List.of()));
        return Files.readAllBytes(pending);
    }

    /** The inventory the processor writes at the absolute path the manifest names. */
    private void writeProcessorInventory(List<TypeName> generatedTypes) throws IOException {
        StringBuilder json = new StringBuilder("{\n  \"schemaVersion\": 2,\n  \"generatedTypes\": [");
        String separator = "\n    ";
        for (TypeName name : generatedTypes) {
            json.append(separator).append('"').append(name).append('"');
            separator = ",\n    ";
        }
        json.append(generatedTypes.isEmpty() ? "]\n}\n" : "\n  ]\n}\n");
        Files.writeString(OutputFile.PROCESSOR_INVENTORY.in(workDirectory), json.toString(),
                StandardCharsets.UTF_8);
    }

    private static Path write(Path file, byte[] content) {
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, content);
            return file;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static List<String> names(Path directory) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.map(entry -> entry.getFileName().toString()).toList();
        }
    }

    private static List<String> sorted(List<String> values) {
        return new TreeSet<>(values).stream().toList();
    }
}
