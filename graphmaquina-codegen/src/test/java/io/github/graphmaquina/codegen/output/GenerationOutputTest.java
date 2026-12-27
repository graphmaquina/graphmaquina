package io.github.graphmaquina.codegen.output;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.GenerationResult;
import io.github.graphmaquina.codegen.StateGraphCodegen;
import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.emit.ApiEmitter;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.FxSources;
import io.github.graphmaquina.codegen.fixture.OutputFile;
import io.github.graphmaquina.codegen.fixture.Requests;
import io.github.graphmaquina.codegen.manifest.CompileManifest;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.manifest.ManifestAssembler;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.manifest.OwnedOutputs;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.RelativePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.Bootstrap;
import io.github.graphmaquina.codegen.source.ProducerJars;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.codegen.source.SymbolicLinks;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Verifies that one generation is published as a coherent set: the manifest describes exactly the files on disk,
 * a run that changes nothing rewrites the same bytes, deleting a reference retires the file it owned, a file the
 * generation does not own is left alone, and a type that an original source declares, or whose file would stand where
 * an original source stands, is refused.
 */
class GenerationOutputTest {

    /** Why a test that looks a file up in another case than its own does not run on every volume. */
    private static final String FINDS_ANOTHER_CASE =
            "only a case-insensitive volume finds a file under another case";

    @TempDir
    Path directory;

    private static final Map<TypeName, String> ORIGINALS = Map.of(
            Fx.DOC_STATUS, FxSources.DOC_STATUS,
            Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION,
            Fx.DOC, """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            public class Doc {
                @GraphProperty
                private DocStatus status;
            }
            """,
            Fx.DOCS, FxSources.DOCS,
            Fx.DOC_ACTIONS, """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            public class DocActions {
                @GraphAction
                public Doc publish(Doc doc) { return doc; }
            }
            """);

    /**
     * Two hosts whose references containers, {@code OuterInnerRefs} and {@code OuterinnerRefs}, differ only in case.
     */
    private static final Map<TypeName, String> CASE_TWINS_OF_TYPES = Map.of(Fx.OUTER, """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            public class Outer {
                public static class Inner {
                    @GraphAction
                    public Doc one(Doc doc) { return doc; }
                }
            }
            """, new TypeName("fx.Outerinner"), """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            public class Outerinner {
                @GraphAction
                public Doc two(Doc doc) { return doc; }
            }
            """);

    /** A host whose two members, {@code approveId} and {@code approveID}, differ only in case. */
    private static final Map<TypeName, String> CASE_TWINS_OF_SYMBOLS = Map.of(new TypeName("fx.Reviews"), """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            public class Reviews {
                @GraphAction public Doc approveId(Doc doc) { return doc; }
                @GraphAction public Doc approveID(Doc doc) { return doc; }
            }
            """);

    @Test
    void publishesEverySourceAndAManifestThatDescribesThem() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        GenerationResult result = StateGraphCodegen.generate(request());

        assertEquals(manifestFile().toAbsolutePath(),
                result.annotationManifest());
        assertEquals(List.of("fx/DocActionsRefs.java", "fx/DocRefs.java", "fx/DocsGraph.java"),
                result.generatedSources().stream().map(file -> output().relativize(file))
                        .filter(file -> file.startsWith(Fx.DIRECTORY)).map(Path::toString).sorted().toList());

        CompileManifest manifest = ManifestCodec.readCompile(result.annotationManifest());
        assertEquals(2, manifest.schemaVersion());
        assertEquals(ToolVersion.current(), manifest.toolVersion());
        assertEquals(Requests.COMPILATION, manifest.local().compilationId());
        assertEquals(List.of(), manifest.dependencies());
        assertEquals(OutputFile.PROCESSOR_INVENTORY.in(Folder.WORK.in(directory)).toAbsolutePath(),
                manifest.processorInventory());
        assertTrue(manifest.ownedSources().contains(Fx.DOCS_GRAPH_SOURCE),
                manifest.ownedSources().toString());
        assertTrue(manifest.ownedSources().stream().anyMatch(owned ->
                owned.value().startsWith("io/github/graphmaquina/generated/bootstrap/GraphCompilation")),
                manifest.ownedSources().toString());
        assertTrue(manifest.local().annotationTypes().contains(Fx.TRANSITIONS),
                manifest.local().annotationTypes().toString());
        assertEquals(published(), manifest.ownedSources().stream().sorted().toList());
    }

    @Test
    void rewritesTheSameBytesWhenNothingChanged() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        StateGraphCodegen.generate(request());
        Map<RelativePath, String> first = contents();

        StateGraphCodegen.generate(request());

        assertEquals(first, contents());
    }

    @Test
    void retiresTheSourcesOfADeletedReferenceAndKeepsWhatItDoesNotOwn() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        StateGraphCodegen.generate(request());
        assertTrue(Files.isRegularFile(generated(Fx.DOC_ACTIONS_REFS)));
        Path manual = generated(UnitFiles.HANDWRITTEN);
        Files.writeString(manual, "package fx;\npublic final class Handwritten {}\n", StandardCharsets.UTF_8);
        String manualBefore = Files.readString(manual, StandardCharsets.UTF_8);
        Path original = original(Fx.DOCS);
        String originalBefore = Files.readString(original, StandardCharsets.UTF_8);

        Files.delete(original(Fx.DOC_ACTIONS));
        StateGraphCodegen.generate(request());

        assertFalse(Files.exists(generated(Fx.DOC_ACTIONS_REFS)));
        assertTrue(Files.isRegularFile(generated(Fx.DOCS_GRAPH)));
        assertEquals(manualBefore, Files.readString(manual, StandardCharsets.UTF_8));
        assertEquals(originalBefore, Files.readString(original, StandardCharsets.UTF_8));
        assertFalse(ManifestCodec.readCompile(OutputFile.ANNOTATION_MANIFEST.in(request().workDirectory()))
                .ownedSources().contains(new RelativePath("fx/DocActionsRefs.java")));
    }

    @Test
    void replacesPriorSpellingSourcesAndBytecodeUsingOnlyTheirInventories() throws IOException {
        SourceFiles.write(sources(), Map.of(Fx.OUTER, """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            public class Outer {
                public static class Inner { @GraphProperty public String _id; }
            }
            """));
        GenerationResult initial = StateGraphCodegen.generate(request());
        CompileManifest current = ManifestCodec.readCompile(initial.annotationManifest());
        RelativePath carrier = current.ownedSources().stream()
                .filter((RelativePath path) -> path.value().contains("GraphCompilation")).findFirst().orElseThrow();
        TypeName oldCarrier = new TypeName(carrier.type().value().replace("GraphCompilation", "GraphCompilation_"));
        for (Path generated : initial.generatedSources()) {
            Files.delete(generated);
        }
        assertThePriorSpellingSourcesCompile(oldCarrier);
        writeTheInventoriesOfThePriorSpelling(initial, current, oldCarrier);
        Path manualSource = generated(UnitFiles.PRIOR_MANUAL);
        Path manualClass = SourceFiles.classFile(request().classesOutput(), UnitFiles.PRIOR_MANUAL);
        String manualBefore = Files.readString(manualSource);
        byte[] classBefore = Files.readAllBytes(manualClass);
        String originalBefore = Files.readString(original(Fx.OUTER));

        StateGraphCodegen.generate(request());
        CompilationOutputs.prepare(request());

        assertTrue(Files.isRegularFile(generated(new TypeName("fx.OuterInnerRefs"))));
        assertTrue(Files.isRegularFile(carrier.under(output())));
        assertFalse(Files.exists(generated(UnitFiles.PRIOR_REFS)));
        assertFalse(Files.exists(generated(oldCarrier)));
        assertFalse(Files.exists(UnitFiles.PRIOR_REFS_CLASS.under(request().classesOutput())));
        assertFalse(Files.exists(UnitFiles.PRIOR_SYMBOL_CLASS.under(request().classesOutput())));
        assertFalse(Files.exists(SourceFiles.classFile(request().classesOutput(), oldCarrier)));
        assertEquals(manualBefore, Files.readString(manualSource));
        org.junit.jupiter.api.Assertions.assertArrayEquals(classBefore, Files.readAllBytes(manualClass));
        assertEquals(originalBefore, Files.readString(original(Fx.OUTER)));
    }

    /**
     * The generated file goes below the generated source root, which never overlaps a source root, so it would
     * overwrite nothing: javac would compile both files and report a duplicate class. The refusal says where each
     * file stands.
     */
    @Test
    void refusesAGeneratedTypeAnOriginalSourceAlreadyDeclares() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        SourceFiles.write(sources(), Map.of(Fx.DOCS_GRAPH, FxSources.DOCS_GRAPH));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertEquals("the generated type fx.DocsGraph would stand at fx/DocsGraph.java below the generated source"
                + " root, where the original source " + original(Fx.DOCS_GRAPH)
                + " stands below its own", failure.getMessage());
        assertFalse(Files.exists(manifestFile()));
    }

    @Test
    void deletesTheManifestWhenTheRunFails() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        StateGraphCodegen.generate(request());
        assertTrue(Files.isRegularFile(manifestFile()));

        SourceFiles.write(sources(), Map.of(Fx.DOCS_GRAPH, FxSources.DOCS_GRAPH));
        assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertFalse(Files.exists(manifestFile()));
    }

    @Test
    void retiresDeletedReferencesAfterRepeatedFailedGenerations() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        StateGraphCodegen.generate(request());
        Path manual = generated(UnitFiles.HANDWRITTEN);
        String handwritten = "package fx; public final class Handwritten {}\n";
        Files.writeString(manual, handwritten);

        SourceFiles.write(sources(), Map.of(Fx.DOCS_GRAPH, FxSources.DOCS_GRAPH));
        for (int attempt = 0; attempt < 2; attempt++) {
            CodegenException failure = assertThrows(CodegenException.class,
                    () -> StateGraphCodegen.generate(request()));
            assertEquals(DiagnosticCode.SG603, failure.code());
            assertFalse(Files.exists(OutputFile.ANNOTATION_MANIFEST.in(request().workDirectory())));
        }
        Files.delete(original(Fx.DOCS_GRAPH));
        Files.delete(original(Fx.DOC_ACTIONS));
        GenerationResult result = StateGraphCodegen.generate(request());

        assertFalse(Files.exists(generated(Fx.DOC_ACTIONS_REFS)));
        assertEquals(handwritten, Files.readString(manual));
        assertEquals(published().stream()
                        .filter(name -> !name.equals(new RelativePath("fx/Handwritten.java"))).toList(),
                ManifestCodec.readCompile(result.annotationManifest()).ownedSources().stream().sorted().toList());
    }

    /**
     * A run that cannot write the pending manifest, here because a directory stands where that manifest is first
     * written, as a full disk would also stop that write, has replaced no source yet. The manifest stays as it was,
     * so once the cause is gone the next run still owns the sources it lists and retires the one a deleted reference
     * left behind, instead of refusing them as unowned files.
     */
    @Test
    void keepsTheManifestWhenThePendingManifestCannotBeWritten() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        GenerationResult first = StateGraphCodegen.generate(request());
        byte[] manifest = Files.readAllBytes(first.annotationManifest());
        Path obstacle = Files.createDirectories(
                first.annotationManifest().resolveSibling("annotation-manifest.pending.json.tmp"));
        Files.delete(original(Fx.DOC_ACTIONS));

        IOException failure = assertThrows(IOException.class, () -> StateGraphCodegen.generate(request()));

        assertTrue(failure.getMessage().contains(obstacle.toString()), failure.getMessage());
        assertTrue(Files.isRegularFile(first.annotationManifest()));
        assertArrayEquals(manifest, Files.readAllBytes(first.annotationManifest()));
        Files.delete(obstacle);
        GenerationResult next = StateGraphCodegen.generate(request());
        assertFalse(Files.exists(generated(Fx.DOC_ACTIONS_REFS)));
        assertEquals(published(),
                ManifestCodec.readCompile(next.annotationManifest()).ownedSources().stream().sorted().toList());
    }

    /**
     * A run that fails once its sources are in place, here because a directory stands where the manifest is first
     * written, still owns them: once the cause is gone the next run replaces them instead of refusing them as unowned
     * files, and leaves nothing but its manifest in the work directory.
     */
    @Test
    void ownsTheSourcesOfARunThatFailedAfterPublishingThem() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        Path work = Files.createDirectories(request().workDirectory());
        Path obstacle = Files.createDirectory(work.resolve("annotation-manifest.json.tmp"));
        assertThrows(IOException.class, () -> StateGraphCodegen.generate(request()));
        assertTrue(Files.isRegularFile(generated(Fx.DOCS_GRAPH)));
        Files.delete(obstacle);

        StateGraphCodegen.generate(request());

        try (Stream<Path> left = Files.list(work)) {
            assertEquals(List.of(OutputFile.ANNOTATION_MANIFEST.in(work)), left.toList());
        }
    }

    /** The staging directory is the generator's own, so whatever an interrupted run left there is removed first. */
    @Test
    void emptiesTheStagingDirectoryBeforeItStagesASource() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        Path staging = Files.createDirectories(request().workDirectory().resolve("generated-staging"));
        Files.writeString(staging.resolve(Fx.DIRECTORY), "stands where the directory of a package goes\n");

        StateGraphCodegen.generate(request());

        assertTrue(Files.isRegularFile(generated(Fx.DOCS_GRAPH)));
    }

    /**
     * Where the work directory lets nothing in or out, the manifest can neither be moved into place nor its temporary
     * file removed: the failure to move it is the one reported, and it carries the other.
     */
    @Test
    void reportsATemporaryManifestItCannotRemoveWithTheFailureThatLeftIt() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        Path work = Files.createDirectories(request().workDirectory());
        Path temporary = Files.writeString(work.resolve("annotation-manifest.pending.json.tmp"), "");
        assumeTrue(work.toFile().setWritable(false) && !Files.isWritable(work), "nothing keeps this account out");
        try {
            IOException failure = assertThrows(IOException.class, () -> StateGraphCodegen.generate(request()));

            assertEquals(1, failure.getSuppressed().length);
            assertTrue(failure.getSuppressed()[0].getMessage().contains(temporary.toString()),
                    failure.getSuppressed()[0].getMessage());
        } finally {
            assertTrue(work.toFile().setWritable(true));
        }
    }

    @Test
    void refusesToOverwriteAnUnownedFileInTheGeneratedSourceDirectory() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        Path manual = generated(Fx.DOC_ACTIONS_REFS);
        Files.createDirectories(manual.getParent());
        String handwritten = "package fx; public final class DocActionsRefs {}\n";
        Files.writeString(manual, handwritten);

        for (int attempt = 0; attempt < 2; attempt++) {
            CodegenException failure = assertThrows(CodegenException.class,
                    () -> StateGraphCodegen.generate(request()));
            assertEquals(DiagnosticCode.SG603, failure.code());
            assertEquals(handwritten, Files.readString(manual));
        }
    }

    /**
     * Deleting the work directory, as deleting {@code build/graphmaquina} or {@code target/graphmaquina} does, while
     * the generated sources stay takes away every record of the files the previous generation wrote. The next runs
     * still refuse to overwrite them, since nothing tells them from files somebody else put there, but say that
     * nothing records them and that clean is the remedy, on every run until the build is cleaned. An inventory of a
     * compilation in the work directory is a record, so the refusal then says nothing more.
     */
    @Test
    void saysThatNothingRecordsTheGeneratedSourcesOnceTheWorkDirectoryIsDeleted() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        StateGraphCodegen.generate(request());
        Map<RelativePath, String> generated = texts();
        deleteTree(request().workDirectory());

        for (int attempt = 0; attempt < 2; attempt++) {
            CodegenException failure = assertThrows(CodegenException.class,
                    () -> StateGraphCodegen.generate(request()));

            assertEquals(DiagnosticCode.SG603, failure.code());
            assertEquals("the generated type fx.DocsGraph would overwrite the unowned file "
                    + generated(Fx.DOCS_GRAPH) + ": nothing in the work directory "
                    + request().workDirectory() + " records a file a previous generation wrote, as when that directory"
                    + " was deleted; if one wrote this file, run clean, or delete the generated sources, then build"
                    + " again", failure.getMessage());
            assertEquals(generated, texts());
        }
        ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(request().workDirectory()),
                new OwnedOutputs(2, List.of(), List.of(), List.of(), List.of()));
        CodegenException recorded = assertThrows(CodegenException.class,
                () -> StateGraphCodegen.generate(request()));
        assertEquals("the generated type fx.DocsGraph would overwrite the unowned file "
                + generated(Fx.DOCS_GRAPH), recorded.getMessage());

        deleteTree(output());
        deleteTree(request().workDirectory());
        StateGraphCodegen.generate(request());
        assertEquals(generated, texts());
    }

    @Test
    void refusesAGeneratedTypeAlreadyPresentInADependency() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        Path work = directory.resolve("dependency");
        Path jar = SourceFiles.compileToJar(work,
                Map.of(Fx.DOCS_GRAPH, FxSources.DOCS_GRAPH),
                directory.resolve("dependency.jar"));
        for (Path dependency : List.of(jar, SourceFiles.jarClasses(work))) {
            GenerationRequest withDependency = withClasspathEntry(dependency);
            CodegenException failure = assertThrows(CodegenException.class,
                    () -> StateGraphCodegen.generate(withDependency));
            assertEquals(DiagnosticCode.SG603, failure.code());
            assertTrue(failure.getMessage().contains("fx.DocsGraph"));
            assertTrue(failure.getMessage().contains(dependency.toString()));
        }
    }

    /**
     * A previous manifest this run cannot read, here one of a schema it does not know, stays where it is: the refusal
     * repeats until the user cleans the build, instead of the next run calling the files that manifest owned unowned.
     */
    @Test
    void keepsAPreviousManifestItCannotReadSoTheRefusalRepeats() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        StateGraphCodegen.generate(request());
        Path manifest = manifestFile();
        String unreadable = Files.readString(manifest).replaceFirst("\"schemaVersion\": 2", "\"schemaVersion\": 99");
        Files.writeString(manifest, unreadable);

        for (int attempt = 0; attempt < 2; attempt++) {
            CodegenException failure =
                    assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));
            assertEquals(DiagnosticCode.SG602, failure.code());
            assertEquals("unsupported schemaVersion 99 in " + manifest + "; expected 2", failure.getMessage());
            assertEquals(unreadable, Files.readString(manifest));
        }
    }

    /**
     * The manifest is replaced whole, never rewritten where it lies, so an interrupted write cannot leave half a
     * manifest that every later run would refuse: a second link to the previous file still reads what it said.
     */
    @Test
    void replacesTheManifestInsteadOfRewritingItInPlace() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        GenerationResult first = StateGraphCodegen.generate(request());
        byte[] previous = Files.readAllBytes(first.annotationManifest());
        Path snapshot = Files.createLink(directory.resolve("snapshot.json"), first.annotationManifest());
        Files.delete(original(Fx.DOC_ACTIONS));

        GenerationResult second = StateGraphCodegen.generate(request());

        assertArrayEquals(previous, Files.readAllBytes(snapshot));
        assertFalse(Arrays.equals(previous, Files.readAllBytes(second.annotationManifest())));
    }

    /**
     * On a case-insensitive volume a machine renamed only in case finds its previous vocabulary under the old
     * spelling. That file is this generator's own, so it is replaced rather than refused as somebody else's.
     */
    @Test
    void replacesItsOwnVocabularyWhenAMachineIsRenamedOnlyInCase() throws IOException {
        assumeTrue(caseInsensitive(directory), FINDS_ANOTHER_CASE);
        TypeName lowerCase = new TypeName("fx.HtmlDocs");
        SourceFiles.write(sources(), withMachine(lowerCase));
        StateGraphCodegen.generate(request());
        assertEquals(List.of("HtmlDocsGraph.java"), vocabularies());
        Files.delete(original(lowerCase));
        SourceFiles.write(sources(), withMachine(new TypeName("fx.HTMLDocs")));

        GenerationResult result = StateGraphCodegen.generate(request());

        assertEquals(List.of("HTMLDocsGraph.java"), vocabularies());
        List<RelativePath> owned = ManifestCodec.readCompile(result.annotationManifest()).ownedSources();
        assertTrue(owned.contains(new RelativePath("fx/HTMLDocsGraph.java")), owned.toString());
        assertFalse(owned.contains(new RelativePath("fx/HtmlDocsGraph.java")), owned.toString());
    }

    /**
     * Reading a file's own name on disk resolves no link: a symbolic link somebody placed in the generated
     * directory stays theirs, even when it points at a file the generation owns.
     */
    @Test
    void refusesToReplaceALinkPlacedInTheGeneratedSourceDirectory() throws IOException {
        Map<TypeName, String> withoutActions = new LinkedHashMap<>(ORIGINALS);
        withoutActions.remove(Fx.DOC_ACTIONS);
        SourceFiles.write(sources(), withoutActions);
        StateGraphCodegen.generate(request());
        Path link = SymbolicLinks.create(generated(Fx.DOC_ACTIONS_REFS),
                generated(Fx.DOCS_GRAPH));
        SourceFiles.write(sources(), ORIGINALS);

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(Files.isSymbolicLink(link));
        assertTrue(Files.isRegularFile(generated(Fx.DOCS_GRAPH)));
    }

    /**
     * A symbolic link inside the generated source output that leads outside it would take a source the previous
     * generation owned out of the output: that file is not deleted, and the generation goes on.
     */
    @Test
    void leavesAPreviouslyOwnedSourceThatASymbolicLinkTakesOutOfTheOutput() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        GenerationResult first = StateGraphCodegen.generate(request());
        CompileManifest manifest = ManifestCodec.readCompile(first.annotationManifest());
        List<RelativePath> owned = new ArrayList<>(manifest.ownedSources());
        owned.add(new RelativePath("link/x.java"));
        ManifestCodec.writeCompile(first.annotationManifest(), new CompileManifest(manifest.schemaVersion(),
                manifest.toolVersion(), manifest.local(), manifest.dependencies(), manifest.processorInventory(),
                owned));
        Path outside = Files.createDirectories(directory.resolve("outside/deep/er"));
        Path victim = Files.writeString(outside.resolve("x.java"), UnitFiles.NOT_GENERATED, StandardCharsets.UTF_8);
        SymbolicLinks.create(output().resolve(SymbolicLinks.LINK), outside);

        StateGraphCodegen.generate(request());

        assertTrue(Files.isRegularFile(victim));
        assertTrue(Files.isRegularFile(generated(Fx.DOCS_GRAPH)));
    }

    /**
     * A symbolic link inside the generated source output that leads outside it would take a generated source out of
     * the output: one that would replace a file there is refused with {@code SG603}, even under a name the previous
     * generation listed, and nothing is written there.
     */
    @Test
    void refusesToReplaceAFileThatASymbolicLinkTakesOutOfTheOutput() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        StateGraphCodegen.generate(request());
        Path outside = Files.createDirectories(directory.resolve("outside/fx"));
        Path victim = Files.writeString(outside.resolve("DocsGraph.java"), UnitFiles.NOT_GENERATED,
                StandardCharsets.UTF_8);
        Files.move(output().resolve(Fx.DIRECTORY), directory.resolve("moved"));
        SymbolicLinks.create(output().resolve(Fx.DIRECTORY), outside);

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("symbolic link"), failure.getMessage());
        assertEquals(UnitFiles.NOT_GENERATED, Files.readString(victim, StandardCharsets.UTF_8));
        assertFalse(Files.exists(outside.resolve("DocRefs.java")));
    }

    /**
     * A symbolic link inside the generated source output that leads outside it, as the directory of a generated
     * source or as one of that directory's parents, would take the source out of the output even where no file
     * stands yet: the generation is refused with {@code SG603}, and nothing is written outside.
     */
    @ParameterizedTest
    @ValueSource(strings = {"fx", "io"})
    void refusesToWriteASourceThroughASymbolicLinkThatLeadsOutOfTheOutput(String linked) throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        Path outside = Files.createDirectories(Folder.OUTSIDE.in(directory));
        SymbolicLinks.create(Files.createDirectories(output()).resolve(linked), outside);

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("symbolic link"), failure.getMessage());
        try (Stream<Path> written = Files.list(outside)) {
            assertEquals(List.of(), written.toList());
        }
    }

    /** javac accepts a top-level type in a file of any name, so a generated type collides with it all the same. */
    @Test
    void refusesAGeneratedTypeAnOriginalSourceDeclaresInAFileOfAnotherName() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        SourceFiles.write(sources(), Map.of(Fx.HELPERS, FxSources.HELPERS_DECLARING_DOC_REFS));

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains(Fx.DOC_REFS.value()), failure.getMessage());
        assertTrue(failure.getMessage().contains("Helpers.java"), failure.getMessage());
        assertFalse(Files.exists(manifestFile()));
    }

    /** A Unicode escape spells the same name to javac, so it hides no collision either. */
    @Test
    void refusesAGeneratedTypeAnOriginalSourceSpellsWithAUnicodeEscape() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        SourceFiles.write(sources(), Map.of(Fx.HELPERS, """
            package fx;
            public class Helpers {}
            final class \\u0044ocRefs {}
            """));

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains(Fx.DOC_REFS.value()), failure.getMessage());
    }

    /** Only a top-level declaration collides: a member type that shares the simple name is another type. */
    @Test
    void acceptsAMemberTypeThatSharesTheSimpleNameOfAGeneratedType() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        SourceFiles.write(sources(), Map.of(Fx.HELPERS, """
            package fx;
            public class Helpers {
                static final class DocRefs {}
            }
            """));

        StateGraphCodegen.generate(request());

        assertTrue(Files.isRegularFile(generated(Fx.DOC_REFS)));
    }

    /**
     * The check for generated types an original source declares reads the sources the generator read, as its one
     * walk read them: a symbolic link back to a directory that contains it is skipped there, as Gradle skips it,
     * so the publication does not stumble over it afterwards.
     */
    @Test
    void publishesWhenASymbolicLinkLoopsBackIntoTheSourceDirectory() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        SymbolicLinks.createLoop(sources());

        GenerationResult result = StateGraphCodegen.generate(request());

        assertTrue(Files.isRegularFile(generated(Fx.DOCS_GRAPH)));
        assertTrue(Files.isRegularFile(result.annotationManifest()));
    }

    /** A generated type declared by a source reached through a linked source root is refused all the same. */
    @Test
    void refusesAGeneratedTypeDeclaredUnderASourceRootThatIsASymbolicLink() throws IOException {
        Path shared = Folder.SHARED.in(directory);
        SourceFiles.write(shared, ORIGINALS);
        SourceFiles.write(shared, Map.of(Fx.HELPERS, FxSources.HELPERS_DECLARING_DOC_REFS));
        Files.createDirectories(sources().getParent());
        SymbolicLinks.create(sources(), shared);

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains(Fx.DOC_REFS.value()), failure.getMessage());
        assertTrue(failure.getMessage().contains("Helpers.java"), failure.getMessage());
    }

    /**
     * A source stands, below its source root, at the path the walk of a directory the request names reached it by
     * or, for a file the request lists, where its package declaration puts it. A hand-written type that only shares
     * the file name of a generated source, in a package that merely ends like the generated one's, is therefore no
     * collision, whether the build lists its sources one by one or names their directory.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void acceptsASourceThatSharesTheFileNameOfAGeneratedSourceInAnotherPackage(boolean listed) throws IOException {
        List<Path> files = new ArrayList<>(SourceFiles.write(sources(), ORIGINALS));
        files.addAll(SourceFiles.write(sources(), Map.of(new TypeName("legacy.fx.DocsGraph"), """
            package legacy.fx;
            public final class DocsGraph {}
            """)));

        StateGraphCodegen.generate(listed ? withSources(files) : request());

        assertTrue(Files.isRegularFile(generated(Fx.DOCS_GRAPH)));
    }

    /**
     * On a case-insensitive volume a hand-written source whose name differs from a generated one only in case is the
     * same file name to the volume. When it declares the type it is named after, javac compiling both would also keep
     * one class file of the two, by default without saying so. The directory the request names is asked the way the
     * volume answers, so that source is refused whatever it declares: that type, or another one.
     */
    @ParameterizedTest
    @ValueSource(strings = {"Docsgraph", "Unrelated"})
    void refusesAnOriginalSourceNamedLikeAGeneratedSourceInAnotherCaseOnACaseInsensitiveVolume(String declared)
            throws IOException {
        assumeTrue(caseInsensitive(directory), FINDS_ANOTHER_CASE);
        SourceFiles.write(sources(), ORIGINALS);
        Path original = SourceFiles.write(sources(), Map.of(UnitFiles.DOCS_GRAPH_IN_ANOTHER_CASE, """
            package fx;
            final class %s {}
            """.formatted(declared))).get(0);

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("fx.DocsGraph would stand at fx/DocsGraph.java below the generated"
                + " source root, where the original source " + original.resolveSibling("DocsGraph.java")
                + " stands below its own"), failure.getMessage());
    }

    /**
     * A listed source of the package {@code fX} stands in another directory than the one of a generated type of
     * {@code fx}, and declares another type here, so carrying the very file name of that type is no collision.
     */
    @Test
    void acceptsAListedSourceOfAPackageThatDiffersInCaseUnderTheFileNameOfAGeneratedSource() throws IOException {
        List<Path> listed = new ArrayList<>(SourceFiles.write(sources(), ORIGINALS));
        listed.addAll(SourceFiles.write(directory.resolve("other"), Map.of(new TypeName("fX.DocsGraph"), """
            package fX;
            final class Unrelated {}
            """)));

        StateGraphCodegen.generate(withSources(listed));

        assertTrue(Files.isRegularFile(generated(Fx.DOCS_GRAPH)));
    }

    /** A listed source that stands exactly where a generated source goes is refused, as one of a directory is. */
    @Test
    void refusesAListedSourceThatStandsWhereAGeneratedSourceGoes() throws IOException {
        List<Path> listed = new ArrayList<>(SourceFiles.write(sources(), ORIGINALS));
        listed.addAll(SourceFiles.write(sources(), Map.of(Fx.DOCS_GRAPH, """
            package fx;
            final class Unrelated {}
            """)));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(withSources(listed)));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("where the original source " + original(Fx.DOCS_GRAPH)
                + " stands below its own"), failure.getMessage());
    }

    /**
     * A listed source whose name differs from a generated one only in case is the same file name to a volume that
     * does not tell names apart by case. The listed file is looked up under the generated name in its own
     * directory, so the volume that holds it decides, and the refusal names it as that volume spells it.
     */
    @Test
    void refusesAListedSourceNamedLikeAGeneratedSourceInAnotherCaseOnACaseInsensitiveVolume() throws IOException {
        assumeTrue(caseInsensitive(directory), FINDS_ANOTHER_CASE);
        List<Path> listed = new ArrayList<>(SourceFiles.write(sources(), ORIGINALS));
        Path original = SourceFiles.write(sources(), Map.of(UnitFiles.DOCS_GRAPH_IN_ANOTHER_CASE, """
            package fx;
            final class Docsgraph {}
            """)).get(0);
        listed.add(original);

        CodegenException failure =
                assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(withSources(listed)));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("fx.DocsGraph would stand at fx/DocsGraph.java below the generated"
                + " source root, where the original source " + original.toRealPath() + " stands below its own on a"
                + " volume that does not tell names apart by case"), failure.getMessage());
    }

    /**
     * A top-level type an original source declares in a file of another name, named like a generated type but for
     * case, compiles to a class file that a class output on a case-insensitive volume does not tell apart from the
     * generated type's, and javac keeps one of the two, by default without saying so. It is refused there, naming
     * both types.
     */
    @Test
    void refusesATypeNamedLikeAGeneratedTypeInAnotherCaseOnACaseInsensitiveClassOutput() throws IOException {
        assumeTrue(caseInsensitive(directory), "only a case-insensitive volume writes two class files as one");
        SourceFiles.write(sources(), ORIGINALS);
        SourceFiles.write(sources(), Map.of(Fx.HELPERS, """
            package fx;
            public class Helpers {}
            final class Docsgraph {}
            """));

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("the generated type fx.DocsGraph differs only in case from"
                + " fx.Docsgraph, which the original source sources/fx/Helpers.java declares"), failure.getMessage());
        assertFalse(Files.exists(manifestFile()));
    }

    /**
     * On a volume that tells names apart by case, a listed source and a type whose names differ from generated ones
     * only in case are other files and other class files, so neither is a collision.
     */
    @Test
    void acceptsNamesThatDifferFromGeneratedOnesOnlyInCaseOnACaseSensitiveVolume() throws IOException {
        assumeFalse(caseInsensitive(directory), "only a case-sensitive volume tells both names apart");
        List<Path> listed = new ArrayList<>(SourceFiles.write(sources(), ORIGINALS));
        listed.addAll(SourceFiles.write(sources(), Map.of(UnitFiles.DOCS_GRAPH_IN_ANOTHER_CASE, """
            package fx;
            final class Docsgraph {}
            """, Fx.HELPERS, """
            package fx;
            public class Helpers {}
            final class Docrefs {}
            """)));

        StateGraphCodegen.generate(withSources(listed));

        assertTrue(Files.isRegularFile(generated(Fx.DOCS_GRAPH)));
        assertTrue(Files.isRegularFile(generated(Fx.DOC_REFS)));
    }

    /**
     * The nested host {@code Outer.Inner} and the top-level host {@code Outerinner} have references containers whose
     * names differ only in case, {@code OuterInnerRefs} and {@code OuterinnerRefs}, while their own files,
     * {@code Outer.java} and {@code Outerinner.java}, coexist on any volume. A volume that does not tell names apart
     * by case holds the two generated files, and the two class files javac compiles from them, as one file, so the
     * generation refuses them there, naming both, before it publishes anything.
     */
    @Test
    void refusesGeneratedTypesThatDifferOnlyInCaseOnACaseInsensitiveVolume() throws IOException {
        assumeTrue(caseInsensitive(directory), "only a case-insensitive volume holds two such files as one");
        SourceFiles.write(sources(), ORIGINALS);
        SourceFiles.write(sources(), CASE_TWINS_OF_TYPES);

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertEquals("the generated types fx.OuterInnerRefs and fx.OuterinnerRefs differ only in case, and the volume"
                + " of the generated sources " + Folder.GENERATED.in(directory) + " does not tell their files apart",
                failure.getMessage());
        assertFalse(Files.exists(output().resolve(Fx.DIRECTORY)));
        assertFalse(Files.exists(manifestFile()));
    }

    /**
     * Two members of one host whose names differ only in case, {@code approveId} and {@code approveID}, have symbol
     * types of distinct names, {@code ApproveId} and {@code ApproveID}, in one container, whose class files a class
     * output that does not tell names apart by case holds as one: javac would keep one of them without a word. The
     * generation refuses them there, naming both members, in the order of their symbols' names, and anchored at the
     * second of them.
     */
    @Test
    void refusesSymbolTypesThatDifferOnlyInCaseOnACaseInsensitiveClassOutput() throws IOException {
        assumeTrue(caseInsensitive(directory), "only a case-insensitive volume holds two such class files as one");
        SourceFiles.write(sources(), ORIGINALS);
        SourceFiles.write(sources(), CASE_TWINS_OF_SYMBOLS);

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertEquals("the generated symbols fx.ReviewsRefs.ApproveID, of fx.Reviews#approveID at"
                + " sources/fx/Reviews.java:5, and fx.ReviewsRefs.ApproveId, of fx.Reviews#approveId at"
                + " sources/fx/Reviews.java:4, differ only in case, and the volume of the class output "
                + Folder.CLASSES.in(directory) + " does not tell their class files apart", failure.getMessage());
        assertEquals(4, failure.location().orElseThrow().line(), failure.getMessage());
        assertFalse(Files.exists(output().resolve(Fx.DIRECTORY)));
    }

    /**
     * On a volume that tells names apart by case, generated types and symbol types whose names differ only in case
     * are other files and other class files, so neither pair is a collision.
     */
    @Test
    void acceptsGeneratedNamesThatDifferOnlyInCaseOnACaseSensitiveVolume() throws IOException {
        assumeFalse(caseInsensitive(directory), "only a case-sensitive volume tells both names apart");
        SourceFiles.write(sources(), ORIGINALS);
        SourceFiles.write(sources(), CASE_TWINS_OF_TYPES);
        SourceFiles.write(sources(), CASE_TWINS_OF_SYMBOLS);

        StateGraphCodegen.generate(request());

        assertTrue(Files.isRegularFile(generated(new TypeName("fx.OuterInnerRefs"))));
        assertTrue(Files.isRegularFile(generated(new TypeName("fx.OuterinnerRefs"))));
        String container = Files.readString(generated(new TypeName("fx.ReviewsRefs")), StandardCharsets.UTF_8);
        assertTrue(container.contains("public static final class ApproveId "), container);
        assertTrue(container.contains("public static final class ApproveID "), container);
    }

    /**
     * A manifest the codec cannot write, here because a dependency it carries holds an unpaired surrogate, which no
     * UTF-8 file can hold, leaves no temporary file behind: the write that failed removes what it began.
     */
    @Test
    void leavesNoTemporaryManifestBehindWhenItCannotBeWritten() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        GenerationRequest request = request();
        GenerationModel model = Bootstrap.inspect(request);
        List<GeneratedSource> emitted = ApiEmitter.emit(model, request.compilationId());
        ExportIndex dependency = new ExportIndex(2, ToolVersion.current(), new CompilationId("other:lib:main"),
                new GenerationModel(List.of(), List.of()), List.of(new TypeName("lib.Orders\ud800.Transition")));
        CompileManifest manifest = ManifestAssembler.assemble(request, model, List.of(), emitted, List.of(dependency));

        assertThrows(IOException.class, () -> GenerationOutput.publish(request, emitted, manifest));

        try (Stream<Path> files = Files.list(Folder.WORK.in(directory))) {
            assertEquals(List.of(), files.map((Path file) -> file.getFileName().toString())
                    .filter((String name) -> name.endsWith(".tmp")).toList());
        }
    }

    /**
     * Publishing on its own reads the original sources only to check the generated types against them: it walks and
     * parses them, and that reading resolves no declaration and opens no classpath. The check for a class a
     * generated type would shadow still opens the archives of the request's classpath, which here are the jars on
     * the class path of this test's JVM. An original source the model could no longer be read from therefore still
     * lets the publication through, while a generated type an original source declares is still refused.
     */
    @Test
    void publishesOnItsOwnAfterParsingTheOriginalSourcesWithoutResolvingThem() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        GenerationRequest request = request();
        GenerationModel model = Bootstrap.inspect(request);
        List<GeneratedSource> emitted = ApiEmitter.emit(model, request.compilationId());
        CompileManifest manifest = ManifestAssembler.assemble(request, model, List.of(), emitted, List.of());
        SourceFiles.write(sources(), Map.of(new TypeName("fx.Unresolved"), """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi
            public interface Unresolved extends Machine<Doc, MissingStatus, DocTransition> {}
            """));
        assertThrows(CodegenException.class, () -> Bootstrap.inspect(request));

        GenerationResult result = GenerationOutput.publish(request, emitted, manifest);

        assertTrue(Files.isRegularFile(generated(Fx.DOCS_GRAPH)));
        assertTrue(Files.isRegularFile(result.annotationManifest()));
        SourceFiles.write(sources(), Map.of(Fx.HELPERS, FxSources.HELPERS_DECLARING_DOC_REFS));
        CodegenException failure =
                assertThrows(CodegenException.class, () -> GenerationOutput.publish(request, emitted, manifest));
        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("fx.DocRefs is already declared by the original source"),
                failure.getMessage());
    }

    /**
     * A caller may put this compilation's own class output on its classpath as the previous run left it. The
     * index published there describes this compilation, never a dependency of it, whatever version wrote it.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void ignoresTheIndexItsOwnClassOutputPublishedInAPreviousRun(boolean writtenByThisVersion) throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        GenerationRequest request = withClasspathEntry(request().classesOutput());
        ProducerJars.published(request.classesOutput(), OutputFile.PUBLISHED_INDEX, new ExportIndex(2,
                writtenByThisVersion ? ToolVersion.current() : new ToolVersion("0.0.1-OTHER"), request.compilationId(),
                new GenerationModel(List.of(), List.of()), List.of(Fx.DEFINITION)));

        GenerationResult result = StateGraphCodegen.generate(request);

        assertEquals(List.of(), ManifestCodec.readCompile(result.annotationManifest()).dependencies());
    }

    /**
     * A classpath file that is not an archive and is not named like one, such as {@code settings.properties}, is
     * read past by javac, by the reading of the dependency indexes and by the check for shadowed classes. One named
     * {@code .jar} or {@code .zip} that is not an archive is refused by javac and by the reading of the indexes;
     * only the check for shadowed classes skips it, as it skips any file that does not open as an archive.
     */
    @Test
    void ignoresAClasspathEntryThatIsNeitherADirectoryNorAnArchive() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        Path settings = Files.writeString(Files.createDirectories(directory.resolve("libs"))
                .resolve("settings.properties"), "mode=strict\n", StandardCharsets.UTF_8);

        GenerationResult result = StateGraphCodegen.generate(withClasspathEntry(settings));

        assertTrue(Files.isRegularFile(result.annotationManifest()));
    }

    /**
     * Writes the sources of the prior spelling of the outputs for {@code fx.Outer}, among them a manual one and the
     * prior carrier {@code oldCarrier}, and asserts that they compile.
     */
    private void assertThePriorSpellingSourcesCompile(TypeName oldCarrier) {
        List<Path> oldFiles = SourceFiles.write(output(), Map.of(
            UnitFiles.PRIOR_REFS, """
                package fx;
                public final class Outer_InnerRefs { public static final class __id {} }
                """,
            oldCarrier,
            "package io.github.graphmaquina.generated.bootstrap; public final class " + oldCarrier.simpleName() + " {}",
            UnitFiles.PRIOR_MANUAL, "package fx; public final class Outer_InnerRefsManual {}"));
        SourceFiles.Compilation compiled = SourceFiles.compileStrict(oldFiles, request().classesOutput());
        assertTrue(compiled.success(), () -> String.valueOf(compiled.messages()));
    }

    /** Records the sources and class files of the prior spelling in the manifest and the owned inventory. */
    private void writeTheInventoriesOfThePriorSpelling(GenerationResult initial, CompileManifest current,
            TypeName oldCarrier) throws IOException {
        List<RelativePath> sources = List.of(UnitFiles.PRIOR_REFS_SOURCE,
            RelativePath.of(SourceFiles.source(Path.of(""), oldCarrier)));
        ManifestCodec.writeCompile(initial.annotationManifest(), new CompileManifest(current.schemaVersion(),
            Fx.TOOL, current.local(), current.dependencies(), current.processorInventory(),
            sources));
        ManifestCodec.writeOwned(OutputFile.OWNED_OUTPUTS.in(request().workDirectory()), new OwnedOutputs(2,
            sources, List.of(UnitFiles.PRIOR_REFS_CLASS, UnitFiles.PRIOR_SYMBOL_CLASS), List.of(),
            List.of(RelativePath.of(SourceFiles.classFile(Path.of(""), oldCarrier)))));
    }

    /** The request of {@link #request()} with {@code sources} as its sources instead. */
    private GenerationRequest withSources(List<Path> sources) {
        GenerationRequest original = request();
        return new GenerationRequest(original.projectDirectory(), sources, original.classpath(),
                original.sourcesOutput(), original.processorSourcesOutput(), original.classesOutput(),
                original.workDirectory(), original.compilationId());
    }

    /** The request of {@link #request()} with {@code entry} appended to its classpath. */
    private GenerationRequest withClasspathEntry(Path entry) {
        GenerationRequest original = request();
        List<Path> classpath = new ArrayList<>(original.classpath());
        classpath.add(entry);
        return new GenerationRequest(original.projectDirectory(), original.sources(), classpath,
                original.sourcesOutput(), original.processorSourcesOutput(), original.classesOutput(),
                original.workDirectory(), original.compilationId());
    }

    private GenerationRequest request() {
        return Requests.of(directory, sources(), Requests.COMPILATION);
    }

    private Path sources() {
        return Folder.SOURCES.in(directory);
    }

    /** The file of the source root named after {@code type}. */
    private Path original(TypeName type) {
        return SourceFiles.source(sources(), type);
    }

    /** The file of the generated source output named after {@code type}. */
    private Path generated(TypeName type) {
        return SourceFiles.source(output(), type);
    }

    private Path manifestFile() {
        return OutputFile.ANNOTATION_MANIFEST.in(Folder.WORK.in(directory));
    }

    /** The originals of {@link #ORIGINALS} with their machine declared as {@code facade} instead. */
    private static Map<TypeName, String> withMachine(TypeName facade) {
        Map<TypeName, String> sources = new LinkedHashMap<>(ORIGINALS);
        sources.put(facade, sources.remove(Fx.DOCS)
                .replace("interface Docs ", "interface " + facade.simpleName() + " "));
        return sources;
    }

    /** The vocabularies in the generated {@code fx} directory, under the names the volume itself reports. */
    private List<String> vocabularies() throws IOException {
        try (Stream<Path> files = Files.list(output().resolve(Fx.DIRECTORY))) {
            return files.map((Path file) -> file.getFileName().toString())
                    .filter((String name) -> name.endsWith("Graph.java")).sorted().toList();
        }
    }

    /** Whether {@code directory} finds a file under a name that differs from the one it was written with in case. */
    private static boolean caseInsensitive(Path directory) throws IOException {
        Path probe = Files.writeString(directory.resolve("case-probe"), "", StandardCharsets.UTF_8);
        try {
            return Files.exists(directory.resolve("CASE-PROBE"));
        } finally {
            Files.delete(probe);
        }
    }

    private Path output() {
        return Folder.GENERATED.in(directory).toAbsolutePath();
    }

    /** Every published file, relative to the generated source root, with forward slashes. */
    private List<RelativePath> published() throws IOException {
        try (Stream<Path> walk = Files.walk(output())) {
            return walk.filter(Files::isRegularFile)
                    .map(file -> new RelativePath(output().relativize(file).toString().replace('\\', '/')))
                    .sorted().toList();
        }
    }

    /** Every published file with its text. */
    private Map<RelativePath, String> texts() throws IOException {
        Map<RelativePath, String> texts = new TreeMap<>();
        for (RelativePath name : published()) {
            texts.put(name, Files.readString(name.under(output()), StandardCharsets.UTF_8));
        }
        return texts;
    }

    /** Deletes {@code root} and everything below it, deepest entry first, as a build's clean deletes it. */
    private static void deleteTree(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path entry : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(entry);
            }
        }
    }

    /** Every published file with its text, and the manifest, so two runs can be compared as a whole. */
    private Map<RelativePath, String> contents() throws IOException {
        Map<RelativePath, String> contents = new TreeMap<>();
        for (RelativePath name : published()) {
            try {
                contents.put(name, Files.readString(name.under(output()), StandardCharsets.UTF_8));
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
        contents.put(OutputFile.ANNOTATION_MANIFEST.path(), Files.readString(manifestFile(), StandardCharsets.UTF_8));
        return contents;
    }
}
