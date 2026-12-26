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

    @TempDir
    Path directory;

    private static final Map<String, String> ORIGINALS = originals();

    private static Map<String, String> originals() {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("fx.DocStatus", """
            package fx;
            public enum DocStatus { DRAFT, PUBLISHED }
            """);
        sources.put("fx.DocTransition", """
            package fx;
            public enum DocTransition { SUBMIT, PUBLISH, ARCHIVE }
            """);
        sources.put("fx.Doc", """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            public class Doc {
                @GraphProperty
                private DocStatus status;
            }
            """);
        sources.put("fx.Docs", """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi
            public interface Docs extends Machine<Doc, DocStatus, DocTransition> {}
            """);
        sources.put("fx.DocActions", """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            public class DocActions {
                @GraphAction
                public Doc publish(Doc doc) { return doc; }
            }
            """);
        return Map.copyOf(sources);
    }

    /**
     * Two hosts whose references containers, {@code OuterInnerRefs} and {@code OuterinnerRefs}, differ only in case.
     */
    private static final Map<String, String> CASE_TWINS_OF_TYPES = Map.of("fx.Outer", """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            public class Outer {
                public static class Inner {
                    @GraphAction
                    public Doc one(Doc doc) { return doc; }
                }
            }
            """, "fx.Outerinner", """
            package fx;
            import io.github.graphmaquina.annotation.GraphAction;
            public class Outerinner {
                @GraphAction
                public Doc two(Doc doc) { return doc; }
            }
            """);

    /** A host whose two members, {@code approveId} and {@code approveID}, differ only in case. */
    private static final Map<String, String> CASE_TWINS_OF_SYMBOLS = Map.of("fx.Reviews", """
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

        assertEquals(directory.resolve("work").resolve("annotation-manifest.json").toAbsolutePath(),
                result.annotationManifest());
        assertEquals(List.of("fx/DocActionsRefs.java", "fx/DocRefs.java", "fx/DocsGraph.java"),
                result.generatedSources().stream().map(file -> output().relativize(file).toString())
                        .filter(name -> name.startsWith("fx")).sorted().toList());

        CompileManifest manifest = ManifestCodec.readCompile(result.annotationManifest());
        assertEquals(2, manifest.schemaVersion());
        assertEquals(ToolVersion.current(), manifest.toolVersion());
        assertEquals(new CompilationId("io.github.graphmaquina:test:main"), manifest.local().compilationId());
        assertEquals(List.of(), manifest.dependencies());
        assertEquals(directory.resolve("work").resolve("processor-inventory.json").toAbsolutePath(),
                manifest.processorInventory());
        assertTrue(manifest.ownedSources().contains(new RelativePath("fx/DocsGraph.java")),
                manifest.ownedSources().toString());
        assertTrue(manifest.ownedSources().stream().anyMatch(owned ->
                owned.value().startsWith("io/github/graphmaquina/generated/bootstrap/GraphCompilation")),
                manifest.ownedSources().toString());
        assertTrue(manifest.local().annotationTypes().contains(new TypeName("fx.DocsGraph.Transitions")),
                manifest.local().annotationTypes().toString());
        assertEquals(published(), manifest.ownedSources().stream().sorted().toList());
    }

    @Test
    void rewritesTheSameBytesWhenNothingChanged() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        StateGraphCodegen.generate(request());
        Map<String, String> first = contents();

        StateGraphCodegen.generate(request());

        assertEquals(first, contents());
    }

    @Test
    void retiresTheSourcesOfADeletedReferenceAndKeepsWhatItDoesNotOwn() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        StateGraphCodegen.generate(request());
        assertTrue(Files.isRegularFile(output().resolve("fx/DocActionsRefs.java")));
        Path manual = output().resolve("fx/Handwritten.java");
        Files.writeString(manual, "package fx;\npublic final class Handwritten {}\n", StandardCharsets.UTF_8);
        String manualBefore = Files.readString(manual, StandardCharsets.UTF_8);
        Path original = sources().resolve("fx/Docs.java");
        String originalBefore = Files.readString(original, StandardCharsets.UTF_8);

        Files.delete(sources().resolve("fx/DocActions.java"));
        StateGraphCodegen.generate(request());

        assertFalse(Files.exists(output().resolve("fx/DocActionsRefs.java")));
        assertTrue(Files.isRegularFile(output().resolve("fx/DocsGraph.java")));
        assertEquals(manualBefore, Files.readString(manual, StandardCharsets.UTF_8));
        assertEquals(originalBefore, Files.readString(original, StandardCharsets.UTF_8));
        assertFalse(ManifestCodec.readCompile(request().workDirectory().resolve("annotation-manifest.json"))
                .ownedSources().contains(new RelativePath("fx/DocActionsRefs.java")));
    }

    @Test
    void replacesPriorSpellingSourcesAndBytecodeUsingOnlyTheirInventories() throws IOException {
        SourceFiles.write(sources(), Map.of("fx.Outer", """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            public class Outer {
                public static class Inner { @GraphProperty public String _id; }
            }
            """));
        GenerationResult initial = StateGraphCodegen.generate(request());
        CompileManifest current = ManifestCodec.readCompile(initial.annotationManifest());
        String carrier = current.ownedSources().stream().map(RelativePath::value)
                .filter(path -> path.contains("GraphCompilation")).findFirst().orElseThrow();
        String oldCarrier = carrier.replace("GraphCompilation", "GraphCompilation_");
        String oldCarrierType = oldCarrier.substring(oldCarrier.lastIndexOf('/') + 1).replace(".java", "");
        for (Path generated : initial.generatedSources()) {
            Files.delete(generated);
        }
        assertThePriorSpellingSourcesCompile(oldCarrierType);
        writeTheInventoriesOfThePriorSpelling(initial, current, oldCarrier);
        Path manualSource = output().resolve("fx/Outer_InnerRefsManual.java");
        Path manualClass = request().classesOutput().resolve("fx/Outer_InnerRefsManual.class");
        String manualBefore = Files.readString(manualSource);
        byte[] classBefore = Files.readAllBytes(manualClass);
        String originalBefore = Files.readString(sources().resolve("fx/Outer.java"));

        StateGraphCodegen.generate(request());
        CompilationOutputs.prepare(request());

        assertTrue(Files.isRegularFile(output().resolve("fx/OuterInnerRefs.java")));
        assertTrue(Files.isRegularFile(output().resolve(carrier)));
        assertFalse(Files.exists(output().resolve("fx/Outer_InnerRefs.java")));
        assertFalse(Files.exists(output().resolve(oldCarrier)));
        assertFalse(Files.exists(request().classesOutput().resolve("fx/Outer_InnerRefs.class")));
        assertFalse(Files.exists(request().classesOutput().resolve("fx/Outer_InnerRefs$__id.class")));
        assertFalse(Files.exists(request().classesOutput().resolve(oldCarrier.replace(".java", ".class"))));
        assertEquals(manualBefore, Files.readString(manualSource));
        org.junit.jupiter.api.Assertions.assertArrayEquals(classBefore, Files.readAllBytes(manualClass));
        assertEquals(originalBefore, Files.readString(sources().resolve("fx/Outer.java")));
    }

    /**
     * The generated file goes below the generated source root, which never overlaps a source root, so it would
     * overwrite nothing: javac would compile both files and report a duplicate class. The refusal says where each
     * file stands.
     */
    @Test
    void refusesAGeneratedTypeAnOriginalSourceAlreadyDeclares() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        SourceFiles.write(sources(), Map.of("fx.DocsGraph", "package fx;\npublic final class DocsGraph {}\n"));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertEquals("the generated type fx.DocsGraph would stand at fx/DocsGraph.java below the generated source"
                + " root, where the original source " + sources().resolve("fx/DocsGraph.java")
                + " stands below its own", failure.getMessage());
        assertFalse(Files.exists(directory.resolve("work").resolve("annotation-manifest.json")));
    }

    @Test
    void deletesTheManifestWhenTheRunFails() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        StateGraphCodegen.generate(request());
        assertTrue(Files.isRegularFile(directory.resolve("work").resolve("annotation-manifest.json")));

        SourceFiles.write(sources(), Map.of("fx.DocsGraph", "package fx;\npublic final class DocsGraph {}\n"));
        assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertFalse(Files.exists(directory.resolve("work").resolve("annotation-manifest.json")));
    }

    @Test
    void retiresDeletedReferencesAfterRepeatedFailedGenerations() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        StateGraphCodegen.generate(request());
        Path manual = output().resolve("fx/Handwritten.java");
        String handwritten = "package fx; public final class Handwritten {}\n";
        Files.writeString(manual, handwritten);

        SourceFiles.write(sources(), Map.of("fx.DocsGraph", "package fx; public final class DocsGraph {}"));
        for (int attempt = 0; attempt < 2; attempt++) {
            CodegenException failure = assertThrows(CodegenException.class,
                    () -> StateGraphCodegen.generate(request()));
            assertEquals(DiagnosticCode.SG603, failure.code());
            assertFalse(Files.exists(request().workDirectory().resolve("annotation-manifest.json")));
        }
        Files.delete(sources().resolve("fx/DocsGraph.java"));
        Files.delete(sources().resolve("fx/DocActions.java"));
        GenerationResult result = StateGraphCodegen.generate(request());

        assertFalse(Files.exists(output().resolve("fx/DocActionsRefs.java")));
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
        Files.delete(sources().resolve("fx/DocActions.java"));

        IOException failure = assertThrows(IOException.class, () -> StateGraphCodegen.generate(request()));

        assertTrue(failure.getMessage().contains(obstacle.toString()), failure.getMessage());
        assertTrue(Files.isRegularFile(first.annotationManifest()));
        assertArrayEquals(manifest, Files.readAllBytes(first.annotationManifest()));
        Files.delete(obstacle);
        GenerationResult next = StateGraphCodegen.generate(request());
        assertFalse(Files.exists(output().resolve("fx/DocActionsRefs.java")));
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
        assertTrue(Files.isRegularFile(output().resolve("fx/DocsGraph.java")));
        Files.delete(obstacle);

        StateGraphCodegen.generate(request());

        try (Stream<Path> left = Files.list(work)) {
            assertEquals(List.of(work.resolve("annotation-manifest.json")), left.toList());
        }
    }

    /** The staging directory is the generator's own, so whatever an interrupted run left there is removed first. */
    @Test
    void emptiesTheStagingDirectoryBeforeItStagesASource() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        Path staging = Files.createDirectories(request().workDirectory().resolve("generated-staging"));
        Files.writeString(staging.resolve("fx"), "stands where the directory of a package goes\n");

        StateGraphCodegen.generate(request());

        assertTrue(Files.isRegularFile(output().resolve("fx/DocsGraph.java")));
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
        Path manual = output().resolve("fx/DocActionsRefs.java");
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
        Map<String, String> generated = texts();
        deleteTree(request().workDirectory());

        for (int attempt = 0; attempt < 2; attempt++) {
            CodegenException failure = assertThrows(CodegenException.class,
                    () -> StateGraphCodegen.generate(request()));

            assertEquals(DiagnosticCode.SG603, failure.code());
            assertEquals("the generated type fx.DocsGraph would overwrite the unowned file "
                    + output().resolve("fx/DocsGraph.java") + ": nothing in the work directory "
                    + request().workDirectory() + " records a file a previous generation wrote, as when that directory"
                    + " was deleted; if one wrote this file, run clean, or delete the generated sources, then build"
                    + " again", failure.getMessage());
            assertEquals(generated, texts());
        }
        ManifestCodec.writeOwned(request().workDirectory().resolve("owned-outputs.json"),
                new OwnedOutputs(2, List.of(), List.of(), List.of(), List.of()));
        CodegenException recorded = assertThrows(CodegenException.class,
                () -> StateGraphCodegen.generate(request()));
        assertEquals("the generated type fx.DocsGraph would overwrite the unowned file "
                + output().resolve("fx/DocsGraph.java"), recorded.getMessage());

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
                Map.of("fx.DocsGraph", "package fx; public final class DocsGraph {}"),
                directory.resolve("dependency.jar"));
        for (Path dependency : List.of(jar, work.resolve("jar-classes"))) {
            GenerationRequest original = request();
            List<Path> classpath = new ArrayList<>(original.classpath());
            classpath.add(dependency);
            GenerationRequest withDependency = new GenerationRequest(original.projectDirectory(), original.sources(),
                    classpath, original.sourcesOutput(), original.processorSourcesOutput(), original.classesOutput(),
                    original.workDirectory(), original.compilationId());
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
        Path manifest = directory.resolve("work").resolve("annotation-manifest.json");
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
        Files.delete(sources().resolve("fx/DocActions.java"));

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
        assumeTrue(caseInsensitive(directory), "only a case-insensitive volume finds a file under another case");
        SourceFiles.write(sources(), withMachine("HtmlDocs"));
        StateGraphCodegen.generate(request());
        assertEquals(List.of("HtmlDocsGraph.java"), vocabularies());
        Files.delete(sources().resolve("fx/HtmlDocs.java"));
        SourceFiles.write(sources(), withMachine("HTMLDocs"));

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
        Map<String, String> withoutActions = new LinkedHashMap<>(ORIGINALS);
        withoutActions.remove("fx.DocActions");
        SourceFiles.write(sources(), withoutActions);
        StateGraphCodegen.generate(request());
        Path link = SymbolicLinks.create(output().resolve("fx/DocActionsRefs.java"),
                output().resolve("fx/DocsGraph.java"));
        SourceFiles.write(sources(), ORIGINALS);

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(Files.isSymbolicLink(link));
        assertTrue(Files.isRegularFile(output().resolve("fx/DocsGraph.java")));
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
        Path victim = Files.writeString(outside.resolve("x.java"), "// not generated\n", StandardCharsets.UTF_8);
        SymbolicLinks.create(output().resolve("link"), outside);

        StateGraphCodegen.generate(request());

        assertTrue(Files.isRegularFile(victim));
        assertTrue(Files.isRegularFile(output().resolve("fx/DocsGraph.java")));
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
        Path victim = Files.writeString(outside.resolve("DocsGraph.java"), "// not generated\n",
                StandardCharsets.UTF_8);
        Files.move(output().resolve("fx"), directory.resolve("moved"));
        SymbolicLinks.create(output().resolve("fx"), outside);

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("symbolic link"), failure.getMessage());
        assertEquals("// not generated\n", Files.readString(victim, StandardCharsets.UTF_8));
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
        Path outside = Files.createDirectories(directory.resolve("outside"));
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
        SourceFiles.write(sources(), Map.of("fx.Helpers", """
            package fx;
            public class Helpers {}
            final class DocRefs {}
            """));

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("fx.DocRefs"), failure.getMessage());
        assertTrue(failure.getMessage().contains("Helpers.java"), failure.getMessage());
        assertFalse(Files.exists(directory.resolve("work").resolve("annotation-manifest.json")));
    }

    /** A Unicode escape spells the same name to javac, so it hides no collision either. */
    @Test
    void refusesAGeneratedTypeAnOriginalSourceSpellsWithAUnicodeEscape() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        SourceFiles.write(sources(), Map.of("fx.Helpers", """
            package fx;
            public class Helpers {}
            final class \\u0044ocRefs {}
            """));

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("fx.DocRefs"), failure.getMessage());
    }

    /** Only a top-level declaration collides: a member type that shares the simple name is another type. */
    @Test
    void acceptsAMemberTypeThatSharesTheSimpleNameOfAGeneratedType() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        SourceFiles.write(sources(), Map.of("fx.Helpers", """
            package fx;
            public class Helpers {
                static final class DocRefs {}
            }
            """));

        StateGraphCodegen.generate(request());

        assertTrue(Files.isRegularFile(output().resolve("fx/DocRefs.java")));
    }

    /**
     * The check for generated types an original source declares reads the sources the generator read, as its one
     * walk read them: a symbolic link back to a directory that contains it is skipped there, as Gradle skips it,
     * so the publication does not stumble over it afterwards.
     */
    @Test
    void publishesWhenASymbolicLinkLoopsBackIntoTheSourceDirectory() throws IOException {
        SourceFiles.write(sources(), ORIGINALS);
        SymbolicLinks.create(sources().resolve("fx/again"), sources());

        GenerationResult result = StateGraphCodegen.generate(request());

        assertTrue(Files.isRegularFile(output().resolve("fx/DocsGraph.java")));
        assertTrue(Files.isRegularFile(result.annotationManifest()));
    }

    /** A generated type declared by a source reached through a linked source root is refused all the same. */
    @Test
    void refusesAGeneratedTypeDeclaredUnderASourceRootThatIsASymbolicLink() throws IOException {
        Path shared = directory.resolve("shared");
        SourceFiles.write(shared, ORIGINALS);
        SourceFiles.write(shared, Map.of("fx.Helpers", """
            package fx;
            public class Helpers {}
            final class DocRefs {}
            """));
        Files.createDirectories(sources().getParent());
        SymbolicLinks.create(sources(), shared);

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("fx.DocRefs"), failure.getMessage());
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
        files.addAll(SourceFiles.write(sources(), Map.of("legacy.fx.DocsGraph", """
            package legacy.fx;
            public final class DocsGraph {}
            """)));

        StateGraphCodegen.generate(listed ? withSources(files) : request());

        assertTrue(Files.isRegularFile(output().resolve("fx/DocsGraph.java")));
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
        assumeTrue(caseInsensitive(directory), "only a case-insensitive volume finds a file under another case");
        SourceFiles.write(sources(), ORIGINALS);
        Path original = SourceFiles.write(sources(), Map.of("fx.Docsgraph", """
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
        listed.addAll(SourceFiles.write(directory.resolve("other"), Map.of("fX.DocsGraph", """
            package fX;
            final class Unrelated {}
            """)));

        StateGraphCodegen.generate(withSources(listed));

        assertTrue(Files.isRegularFile(output().resolve("fx/DocsGraph.java")));
    }

    /** A listed source that stands exactly where a generated source goes is refused, as one of a directory is. */
    @Test
    void refusesAListedSourceThatStandsWhereAGeneratedSourceGoes() throws IOException {
        List<Path> listed = new ArrayList<>(SourceFiles.write(sources(), ORIGINALS));
        listed.addAll(SourceFiles.write(sources(), Map.of("fx.DocsGraph", """
            package fx;
            final class Unrelated {}
            """)));

        CodegenException failure =
                assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(withSources(listed)));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("where the original source " + sources().resolve("fx/DocsGraph.java")
                + " stands below its own"), failure.getMessage());
    }

    /**
     * A listed source whose name differs from a generated one only in case is the same file name to a volume that
     * does not tell names apart by case. The listed file is looked up under the generated name in its own
     * directory, so the volume that holds it decides, and the refusal names it as that volume spells it.
     */
    @Test
    void refusesAListedSourceNamedLikeAGeneratedSourceInAnotherCaseOnACaseInsensitiveVolume() throws IOException {
        assumeTrue(caseInsensitive(directory), "only a case-insensitive volume finds a file under another case");
        List<Path> listed = new ArrayList<>(SourceFiles.write(sources(), ORIGINALS));
        Path original = SourceFiles.write(sources(), Map.of("fx.Docsgraph", """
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
        SourceFiles.write(sources(), Map.of("fx.Helpers", """
            package fx;
            public class Helpers {}
            final class Docsgraph {}
            """));

        CodegenException failure = assertThrows(CodegenException.class, () -> StateGraphCodegen.generate(request()));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertTrue(failure.getMessage().contains("the generated type fx.DocsGraph differs only in case from"
                + " fx.Docsgraph, which the original source sources/fx/Helpers.java declares"), failure.getMessage());
        assertFalse(Files.exists(directory.resolve("work").resolve("annotation-manifest.json")));
    }

    /**
     * On a volume that tells names apart by case, a listed source and a type whose names differ from generated ones
     * only in case are other files and other class files, so neither is a collision.
     */
    @Test
    void acceptsNamesThatDifferFromGeneratedOnesOnlyInCaseOnACaseSensitiveVolume() throws IOException {
        assumeFalse(caseInsensitive(directory), "only a case-sensitive volume tells both names apart");
        List<Path> listed = new ArrayList<>(SourceFiles.write(sources(), ORIGINALS));
        listed.addAll(SourceFiles.write(sources(), Map.of("fx.Docsgraph", """
            package fx;
            final class Docsgraph {}
            """, "fx.Helpers", """
            package fx;
            public class Helpers {}
            final class Docrefs {}
            """)));

        StateGraphCodegen.generate(withSources(listed));

        assertTrue(Files.isRegularFile(output().resolve("fx/DocsGraph.java")));
        assertTrue(Files.isRegularFile(output().resolve("fx/DocRefs.java")));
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
                + " of the generated sources " + directory.resolve("generated") + " does not tell their files apart",
                failure.getMessage());
        assertFalse(Files.exists(output().resolve("fx")));
        assertFalse(Files.exists(directory.resolve("work").resolve("annotation-manifest.json")));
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
                + directory.resolve("classes") + " does not tell their class files apart", failure.getMessage());
        assertEquals(4, failure.location().orElseThrow().line(), failure.getMessage());
        assertFalse(Files.exists(output().resolve("fx")));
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

        assertTrue(Files.isRegularFile(output().resolve("fx/OuterInnerRefs.java")));
        assertTrue(Files.isRegularFile(output().resolve("fx/OuterinnerRefs.java")));
        String container = Files.readString(output().resolve("fx/ReviewsRefs.java"), StandardCharsets.UTF_8);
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

        try (Stream<Path> files = Files.list(directory.resolve("work"))) {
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
        SourceFiles.write(sources(), Map.of("fx.Unresolved", """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi
            public interface Unresolved extends Machine<Doc, MissingStatus, DocTransition> {}
            """));
        assertThrows(CodegenException.class, () -> Bootstrap.inspect(request));

        GenerationResult result = GenerationOutput.publish(request, emitted, manifest);

        assertTrue(Files.isRegularFile(output().resolve("fx/DocsGraph.java")));
        assertTrue(Files.isRegularFile(result.annotationManifest()));
        SourceFiles.write(sources(), Map.of("fx.Helpers", """
            package fx;
            public class Helpers {}
            final class DocRefs {}
            """));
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
        Path published = Files.createDirectories(request.classesOutput().resolve("META-INF/graphmaquina"))
                .resolve("exports.json");
        ManifestCodec.writeExports(published, new ExportIndex(2,
                writtenByThisVersion ? ToolVersion.current() : new ToolVersion("0.0.1-OTHER"), request.compilationId(),
                new GenerationModel(List.of(), List.of()), List.of(new TypeName("fx.DocsGraph.Definition"))));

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
     * prior carrier of the type {@code oldCarrierType}, and asserts that they compile.
     */
    private void assertThePriorSpellingSourcesCompile(String oldCarrierType) {
        List<Path> oldFiles = SourceFiles.write(output(), Map.of(
            "fx.Outer_InnerRefs", """
                package fx;
                public final class Outer_InnerRefs { public static final class __id {} }
                """,
            "io.github.graphmaquina.generated.bootstrap." + oldCarrierType,
            "package io.github.graphmaquina.generated.bootstrap; public final class " + oldCarrierType + " {}",
            "fx.Outer_InnerRefsManual", "package fx; public final class Outer_InnerRefsManual {}"));
        SourceFiles.Compilation compiled = SourceFiles.compileStrict(oldFiles, request().classesOutput());
        assertTrue(compiled.success(), () -> String.valueOf(compiled.messages()));
    }

    /** Records the sources and class files of the prior spelling in the manifest and the owned inventory. */
    private void writeTheInventoriesOfThePriorSpelling(GenerationResult initial, CompileManifest current,
            String oldCarrier) throws IOException {
        ManifestCodec.writeCompile(initial.annotationManifest(), new CompileManifest(current.schemaVersion(),
            new ToolVersion("2.0.0-test"), current.local(), current.dependencies(), current.processorInventory(),
            List.of(new RelativePath("fx/Outer_InnerRefs.java"), new RelativePath(oldCarrier))));
        ManifestCodec.writeOwned(request().workDirectory().resolve("owned-outputs.json"), new OwnedOutputs(2,
            List.of(new RelativePath("fx/Outer_InnerRefs.java"), new RelativePath(oldCarrier)),
            List.of(new RelativePath("fx/Outer_InnerRefs.class"), new RelativePath("fx/Outer_InnerRefs$__id.class")),
            List.of(),
            List.of(new RelativePath(oldCarrier.replace(".java", ".class")))));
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
        return new GenerationRequest(directory, List.of(sources()), SourceFiles.classpath(),
                directory.resolve("generated"), directory.resolve("processor-generated"),
                directory.resolve("classes"), directory.resolve("work"),
                new CompilationId("io.github.graphmaquina:test:main"));
    }

    private Path sources() {
        return directory.resolve("sources");
    }

    /** The originals of {@link #ORIGINALS} with their machine declared as {@code fx.<facade>} instead. */
    private static Map<String, String> withMachine(String facade) {
        Map<String, String> sources = new LinkedHashMap<>(ORIGINALS);
        sources.remove("fx.Docs");
        sources.put("fx." + facade, ORIGINALS.get("fx.Docs").replace("interface Docs ", "interface " + facade + " "));
        return sources;
    }

    /** The vocabularies in the generated {@code fx} directory, under the names the volume itself reports. */
    private List<String> vocabularies() throws IOException {
        try (Stream<Path> files = Files.list(output().resolve("fx"))) {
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
        return directory.resolve("generated").toAbsolutePath();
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
    private Map<String, String> texts() throws IOException {
        Map<String, String> texts = new TreeMap<>();
        for (RelativePath name : published()) {
            texts.put(name.value(), Files.readString(name.under(output()), StandardCharsets.UTF_8));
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
    private Map<String, String> contents() throws IOException {
        Map<String, String> contents = new TreeMap<>();
        for (RelativePath name : published()) {
            try {
                contents.put(name.value(), Files.readString(name.under(output()), StandardCharsets.UTF_8));
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
        contents.put("annotation-manifest.json", Files.readString(
                directory.resolve("work").resolve("annotation-manifest.json"), StandardCharsets.UTF_8));
        return contents;
    }
}
