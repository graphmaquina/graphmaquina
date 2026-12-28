package io.github.graphmaquina.codegen.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.CommandLine;
import io.github.graphmaquina.codegen.ExportRequest;
import io.github.graphmaquina.codegen.GenerationFiles;
import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.OutputFile;
import io.github.graphmaquina.codegen.fixture.RequestFile;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.output.CaseFolding;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.export.GraphView;
import io.github.graphmaquina.export.GraphvizExporter;
import io.github.graphmaquina.name.TransitionName;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The export draws every machine a class output publishes through its companion's {@code structure()}, with the
 * {@code graphmaquina-core} of the classpath it is given, and owns the {@code .dot} files of its output directory.
 * The companions here are written by hand, as the processor writes their {@code structure()}.
 */
class DotExportTest {

    private static final CompilationId COMPILATION = new CompilationId("fx:things:main");
    /** What a diagram that an earlier export wrote holds. */
    private static final String EARLIER_DIAGRAM = "digraph {}\n";

    @TempDir
    Path directory;

    @Test
    void writesOneDotPerGraphNamedAfterTheFacadeAsTheExporterRendersIt() throws Exception {
        Path classes = compile(Published.THINGS);
        publish(classes, Published.THINGS);

        List<Path> written = DotExport.export(request(classes));

        Path diagram = diagramOfThings().toAbsolutePath();
        assertEquals(List.of(diagram), written);
        assertEquals(expected(classes, Published.THINGS.companion()),
                Files.readString(diagram, StandardCharsets.UTF_8));
    }

    @Test
    void theCommandPrintsThePathOfEachDiagramItWrote() throws Exception {
        Path classes = compile(Published.THINGS);
        publish(classes, Published.THINGS);

        assertEquals(new CommandLine(0,
                List.of(diagramOfThings().toAbsolutePath().toString()), List.of()),
                command(classes));
    }

    /**
     * An error of the JVM is reported like any other failure when the stack ran out, which leaves the JVM sound. Any
     * other one, such as an exhausted heap or the internal error raised here, reaches the caller, since a JVM in that
     * state cannot be trusted to report anything.
     */
    @Test
    void theCommandReportsAStackOverflowAndLetsAnyOtherErrorOfTheJvmThrough() throws Exception {
        Path broken = compile(Map.of(Published.THINGS.companion(),
                Published.THINGS.companionSource(throwing(InternalError.class))));
        publish(broken, Published.THINGS);
        assertEquals("no init", assertThrows(InternalError.class, () -> command(broken)).getMessage());

        Path overflowing = compile(Map.of(Published.THINGS.companion(),
                Published.THINGS.companionSource(throwing(StackOverflowError.class))));
        assertEquals(new CommandLine(1, List.of(), List.of("graphmaquina: export-dot failed for "
                + exportRequest() + ": java.lang.StackOverflowError: no init")),
                command(overflowing));
    }

    @Test
    void writesTheDiagramsInTheOrderOfTheIndex() throws Exception {
        Path classes = compile(Published.THINGS, Published.THINGS_OF_ANOTHER_PACKAGE);
        publish(classes, Published.THINGS_OF_ANOTHER_PACKAGE, Published.THINGS);

        List<Path> written = DotExport.export(request(classes));

        assertEquals(List.of(diagramOfThings().toAbsolutePath(),
                diagrams().resolve("q.Things.dot").toAbsolutePath()), written);
    }

    @Test
    void removesStaleDiagramsAndNothingElse() throws Exception {
        Path classes = compile(Published.THINGS);
        publish(classes, Published.THINGS);
        Path output = Files.createDirectories(diagrams());
        Path stale = Files.writeString(output.resolve("p.Renamed.dot"), EARLIER_DIAGRAM);
        Path notes = Files.writeString(output.resolve("notes.txt"), "kept\n");
        Path nested = Files.createDirectories(output.resolve("nested.dot"));

        DotExport.export(request(classes));

        assertFalse(Files.exists(stale));
        assertEquals("kept\n", Files.readString(notes));
        assertTrue(Files.isDirectory(nested));
        assertTrue(Files.isRegularFile(diagramOfThings()));
    }

    @Test
    void aCompilationWithoutMachinesWritesNothingAndRemovesStaleDiagrams() throws Exception {
        Path classes = compile(Published.THINGS);
        publish(classes);
        Files.createDirectories(diagrams());
        Path stale = Files.writeString(diagramOfThings(), EARLIER_DIAGRAM);

        assertEquals(List.of(), DotExport.export(request(classes)));
        assertFalse(Files.exists(stale));
    }

    @Test
    void aCompilationWithoutMachinesLoadsNothingSoItsClasspathNeedsNoCore() throws Exception {
        Path classes = compile(Published.THINGS);
        publish(classes);

        ExportRequest withoutCore = new ExportRequest(classes, List.of(classes), diagrams());

        assertEquals(List.of(), DotExport.export(withoutCore));
        assertTrue(Files.isDirectory(diagrams()));
    }

    @Test
    void aClassOutputWithoutAnIndexIsRefused() throws Exception {
        Path classes = compile(Published.THINGS);

        CodegenException refused = assertThrows(CodegenException.class, () -> DotExport.export(request(classes)));

        assertEquals(DiagnosticCode.SG602, refused.code());
        assertTrue(refused.getMessage().contains("publishes no StateGraph index at "
                + OutputFile.PUBLISHED_INDEX.in(classes)), refused.getMessage());
        assertFalse(Files.exists(diagrams()));
    }

    @Test
    void anIndexOfAnotherToolVersionIsRefused() throws Exception {
        Path classes = compile(Published.THINGS);
        ProducerIndex.write(classes, new ExportIndex(GenerationFiles.SCHEMA_VERSION, Fx.OTHER_TOOL,
                COMPILATION, new GenerationModel(List.of(Published.THINGS.graph()), List.of()),
                List.of()));

        CodegenException refused = assertThrows(CodegenException.class, () -> DotExport.export(request(classes)));

        assertEquals(DiagnosticCode.SG602, refused.code());
        assertTrue(refused.getMessage().contains("was written by tool version 0.0.0-other; this tool is "
                + ToolVersion.current()), refused.getMessage());
    }

    @Test
    void aCompanionThatCannotBeDrawnIsReportedWithItsCauseAndNothingIsWritten() throws Exception {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(Published.THINGS.companion(), Published.THINGS.companionSource(""));
        sources.put(Published.BROKEN.companion(),
                Published.BROKEN.companionSource(throwing(IllegalStateException.class)));
        Path classes = compile(sources);
        publish(classes, Published.THINGS, Published.BROKEN);

        IllegalStateException failed =
                assertThrows(IllegalStateException.class, () -> DotExport.export(request(classes)));

        assertEquals("cannot draw the machine q.Broken through q.BrokenRuntime.structure()", failed.getMessage());
        assertTrue(failed.getCause() instanceof ExceptionInInitializerError, String.valueOf(failed.getCause()));
        assertEquals("no init", failed.getCause().getCause().getMessage());
        assertFalse(Files.exists(diagrams()));
    }

    @Test
    void aClasspathWithoutTheCoreIsReported() throws Exception {
        Path classes = compile(Published.THINGS);
        publish(classes, Published.THINGS);

        IllegalStateException failed = assertThrows(IllegalStateException.class, () -> DotExport.export(
                new ExportRequest(classes, List.of(classes), diagrams())));

        assertTrue(failed.getMessage().contains("holds no usable graphmaquina-core"), failed.getMessage());
    }

    @Test
    void namesThatFoldTogetherAreRefusedOnAVolumeThatDoesNotTellThemApart() throws Exception {
        assumeTrue(CaseFolding.folds(directory), "the volume of the temporary directory tells names apart by case");
        // The facade Things nested in p.Outer and the facade Things of the package p.outer: their companions,
        // p.OuterThingsRuntime and p.outer.ThingsRuntime, are distinct files, their diagrams are not.
        Path classes = compile(Published.NESTED_THINGS, Published.THINGS_OF_A_FOLDED_PACKAGE);
        publish(classes, Published.NESTED_THINGS, Published.THINGS_OF_A_FOLDED_PACKAGE);

        CodegenException refused = assertThrows(CodegenException.class, () -> DotExport.export(request(classes)));

        assertEquals(DiagnosticCode.SG603, refused.code());
        assertTrue(refused.getMessage().startsWith(
                "the diagrams p.Outer.Things.dot and p.outer.Things.dot would take one file"), refused.getMessage());
        assertFalse(Files.exists(diagrams()));
    }

    /** The simple name of the companion of every top-level machine {@code Things}. */
    private static final SimpleName THINGS_RUNTIME = new SimpleName("ThingsRuntime");
    /** The packages of most machines, each of which declares a {@code Things}. */
    private static final PackageName P = new PackageName("p");
    private static final PackageName Q = new PackageName("q");

    /** The machines the tests publish, each with the companion its package declares for it. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private enum Published {

        THINGS(P, new TypeName("p.Things"), THINGS_RUNTIME),
        THINGS_OF_ANOTHER_PACKAGE(Q, new TypeName("q.Things"), THINGS_RUNTIME),
        BROKEN(Q, new TypeName("q.Broken"), new SimpleName("BrokenRuntime")),
        /** A machine declared by a type whose name folds to that of the package {@code p.outer}. */
        NESTED_THINGS(P, new TypeName("p.Outer.Things"), new SimpleName("OuterThingsRuntime")),
        THINGS_OF_A_FOLDED_PACKAGE(new PackageName("p.outer"), new TypeName("p.outer.Things"),
                THINGS_RUNTIME);

        private final PackageName packageName;
        private final TypeName facade;
        private final SimpleName companion;

        TypeName companion() {
            return packageName.type(companion);
        }

        /**
         * The companion of this machine, of two states and one edge, whose {@code structure()} builds its definition
         * with the DSL, with {@code members} added to its body.
         */
        String companionSource(String members) {
            return """
                package %1$s;
                import io.github.graphmaquina.api.GraphDefinition;
                import io.github.graphmaquina.api.MachineKey;
                import io.github.graphmaquina.codegen.fixture.Refusal;
                import io.github.graphmaquina.dsl.StateGraph;
                public final class %2$s {
                %3$s    public enum Status { NEW, DONE }
                    public enum Change { FINISH }
                    public static final class Thing { }
                    public static GraphDefinition<Thing, Status, Change> structure() {
                        return StateGraph.define(MachineKey.of(Thing.class, Status.class, Change.class))
                                .initial(Status.NEW).terminal(Status.DONE)
                                .statePolicy(Status.NEW, Refusal.OUT_OF_ORDER)
                                .transition(Change.FINISH, Status.NEW, Status.DONE).endTransition()
                                .build();
                    }
                }
                """.formatted(packageName, companion, members);
        }

        /** The index entry of this machine. */
        GraphDescriptor graph() {
            return new GraphDescriptor(facade, packageName, new RenderedType(packageName + ".Thing"),
                    new TypeName(packageName + ".Status"), List.of(Fx.NEW, Fx.DONE),
                    new TypeName(packageName + ".Change"), List.of(new TransitionName("FINISH")), List.of(),
                    new SourceLocation(new SourcePath("src/" + facade + SourceFiles.SUFFIX), 1, 1));
        }
    }

    /** A static initializer that throws a {@code thrown} of {@code java.lang} with the message {@code no init}. */
    private static String throwing(Class<? extends Throwable> thrown) {
        return "    static { if (Boolean.parseBoolean(\"true\")) {\n"
                + "        throw new " + thrown.getSimpleName() + "(\"no init\");\n    } }\n";
    }

    /** Runs {@code export-dot} over the {@link #request} of {@code classes}. */
    private CommandLine command(Path classes) throws IOException {
        ManifestCodec.writeExportRequest(exportRequest(), request(classes));
        return CommandLine.run(CommandLine.Operation.EXPORT_DOT, exportRequest());
    }

    private Path exportRequest() {
        return RequestFile.EXPORT.in(directory);
    }

    /** The directory the diagrams are written to. */
    private Path diagrams() {
        return directory.resolve("dot");
    }

    /** The diagram of {@link Published#THINGS}. */
    private Path diagramOfThings() {
        return diagrams().resolve("p.Things.dot");
    }

    /** Compiles the companions of {@code machines}, none of which fails to load. */
    private Path compile(Published... machines) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        for (Published machine : machines) {
            sources.put(machine.companion(), machine.companionSource(""));
        }
        return compile(sources);
    }

    private Path compile(Map<TypeName, String> sources) {
        Path classes = Folder.CLASSES.in(directory);
        List<Path> files = SourceFiles.write(Folder.SOURCES.in(directory), sources);
        SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, classes);
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        return classes;
    }

    /** Publishes in {@code classes} the index that describes {@code machines}, in that order. */
    private static void publish(Path classes, Published... machines) throws IOException {
        List<GraphDescriptor> graphs = Arrays.stream(machines).map(Published::graph).toList();
        ProducerIndex.write(classes, new ExportIndex(GenerationFiles.SCHEMA_VERSION, ToolVersion.current(),
                COMPILATION, new GenerationModel(graphs, List.of()), List.of()));
    }

    /** The request over {@code classes} and the classpath of this test, which holds {@code graphmaquina-core}. */
    private ExportRequest request(Path classes) {
        List<Path> classpath = new ArrayList<>();
        classpath.add(classes);
        classpath.addAll(SourceFiles.classpath());
        return new ExportRequest(classes, classpath, diagrams());
    }

    /** What the exporter of this test's own core renders for {@code companion}'s {@code structure()}. */
    private static String expected(Path classes, TypeName companion) throws Exception {
        try (URLClassLoader loader = new URLClassLoader(new URL[] {classes.toUri().toURL()},
                DotExportTest.class.getClassLoader())) {
            GraphDefinition<?, ?, ?> definition =
                    (GraphDefinition<?, ?, ?>) loader.loadClass(companion.value()).getMethod("structure").invoke(null);
            return GraphvizExporter.render(GraphView.of(definition));
        }
    }

    /** Writes a published index into a class output, as the completion of a compilation leaves it. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private static final class ProducerIndex {

        static void write(Path classes, ExportIndex index) throws IOException {
            Path published = OutputFile.PUBLISHED_INDEX.in(classes);
            Files.createDirectories(published.getParent());
            ManifestCodec.writeExports(published, index);
        }
    }
}
