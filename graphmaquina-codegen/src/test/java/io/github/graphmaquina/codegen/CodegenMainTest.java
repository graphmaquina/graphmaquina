package io.github.graphmaquina.codegen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.CommandLine.Operation;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.FxSources;
import io.github.graphmaquina.codegen.fixture.OutputFile;
import io.github.graphmaquina.codegen.fixture.RequestFile;
import io.github.graphmaquina.codegen.manifest.CompileManifest;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.ProducerJars;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The command line a build plugin drives, exercised the way a plugin drives it: a separate JVM, one operation
 * and one request file per invocation, an exit status the build can act on and directories that changed. What does
 * not depend on that JVM is verified on {@link CodegenMain#run} itself, whose result is that exit status.
 *
 * <p>Nothing is caught and continued: an operation that cannot run leaves a non-zero status and a message on
 * the error stream naming the operation, the request file and the cause, so a build never carries on with the
 * generation of a previous run.</p>
 */
class CodegenMainTest {

    private static final String MAIN = "io.github.graphmaquina.codegen.CodegenMain";
    private static final String GENERATE = Operation.GENERATE.toString();
    private static final String USAGE = "usage: " + MAIN
            + " <generate|prepare-compile|complete-compile|export-dot|list-exports> --request <file>";
    private static final String CARRIER_PACKAGE = "io/github/graphmaquina/generated/bootstrap";

    @TempDir
    Path directory;

    /** One invocation of the tool: what it wrote, error stream and standard output merged, and the status it left. */
    private record Invocation(int exitCode, String errors) { }

    @Test
    void generatesPreparesAndCompletesOneCompilation() throws IOException {
        Path request = request();

        assertEquals(0, run(Operation.GENERATE, request).exitCode());
        assertTrue(Files.isRegularFile(OutputFile.ANNOTATION_MANIFEST.in(Folder.WORK.in(directory))));
        assertTrue(Files.isRegularFile(SourceFiles.source(bootstrap(), Fx.DOCS_GRAPH)));

        Files.createDirectories(OutputFile.PUBLISHED_INDEX.in(Folder.CLASSES.in(directory)).getParent());
        Files.writeString(OutputFile.PUBLISHED_INDEX.in(Folder.CLASSES.in(directory)), "stale", StandardCharsets.UTF_8);
        assertEquals(0, run(Operation.PREPARE_COMPILE, request).exitCode());
        assertFalse(Files.exists(OutputFile.PUBLISHED_INDEX.in(Folder.CLASSES.in(directory))));
        assertTrue(Files.isRegularFile(OutputFile.PENDING_OWNED_OUTPUTS.in(Folder.WORK.in(directory))));

        compile();
        byte[] index = writeProvisionalIndex();
        writeProcessorInventory();

        assertEquals(0, run(Operation.COMPLETE_COMPILE, request).exitCode());
        assertArrayEquals(index, Files.readAllBytes(OutputFile.PUBLISHED_INDEX.in(Folder.CLASSES.in(directory))));
        assertFalse(Files.exists(OutputFile.PENDING_INDEX.in(Folder.CLASSES.in(directory))));
        assertFalse(Files.exists(Folder.CLASSES.in(directory).resolve(CARRIER_PACKAGE)));
        assertTrue(Files.isRegularFile(OutputFile.OWNED_OUTPUTS.in(Folder.WORK.in(directory))));
        assertFalse(Files.exists(OutputFile.PENDING_OWNED_OUTPUTS.in(Folder.WORK.in(directory))));
    }

    @Test
    void refusesAnUnknownOperationAndArgumentsItDoesNotAccept() throws IOException {
        Path request = request();

        Invocation unknown = run(Operation.COMPILE, request);
        assertEquals(2, unknown.exitCode(), unknown.errors());
        assertTrue(unknown.errors().contains(Operation.COMPILE.toString()), unknown.errors());

        Invocation extra = launch(
                List.of(GENERATE, CommandLine.REQUEST_OPTION, request.toString(), "--force"));
        assertEquals(2, extra.exitCode(), extra.errors());

        Invocation missing = launch(List.of(GENERATE));
        assertEquals(2, missing.exitCode(), missing.errors());

        Invocation misspelled = launch(List.of(GENERATE, "-request", request.toString()));
        assertEquals(2, misspelled.exitCode(), misspelled.errors());
        assertTrue(misspelled.errors().contains(CommandLine.REQUEST_OPTION), misspelled.errors());
    }

    @Test
    void saysWhatIsWrongWithTheArgumentsAndHowToCallTheTool() {
        assertEquals(new CommandLine(2, List.of(), List.of("graphmaquina: expected one operation and --request <file>,"
                + " got 2 argument(s): generate --request", USAGE)),
                CommandLine.run(GENERATE, CommandLine.REQUEST_OPTION));
        assertEquals(new CommandLine(2, List.of(), List.of("graphmaquina: unknown operation 'compile'; expected one of"
                + " generate, prepare-compile, complete-compile, export-dot, list-exports", USAGE)),
                CommandLine.run(Operation.COMPILE, Path.of("request.json")));
        assertEquals(new CommandLine(2, List.of(), List.of("graphmaquina: generate: expected --request as the second"
                + " argument, got '-request'", USAGE)), CommandLine.run(GENERATE, "-request", "request.json"));
    }

    /** The three steps print nothing and return 0, each only after it left on disk what the next one needs. */
    @Test
    void returnsZeroWhenAStepOfACompilationCompleted() throws IOException {
        CommandLine completed = new CommandLine(0, List.of(), List.of());
        Path request = request();

        assertEquals(completed, CommandLine.run(Operation.GENERATE, request));
        assertTrue(Files.isRegularFile(SourceFiles.source(bootstrap(), Fx.DOCS_GRAPH)));
        assertEquals(completed, CommandLine.run(Operation.PREPARE_COMPILE, request));
        assertTrue(Files.isRegularFile(OutputFile.PENDING_OWNED_OUTPUTS.in(Folder.WORK.in(directory))));
        compile();
        byte[] index = writeProvisionalIndex();
        writeProcessorInventory();
        assertEquals(completed, CommandLine.run(Operation.COMPLETE_COMPILE, request));
        assertArrayEquals(index, Files.readAllBytes(OutputFile.PUBLISHED_INDEX.in(Folder.CLASSES.in(directory))));
    }

    @Test
    void returnsOneAndReportsAnOperationThatFailed() throws IOException {
        Path request = directory.resolve("absent-request.json");

        assertEquals(new CommandLine(1, List.of(), List.of("graphmaquina: generate failed for " + request
                + ": java.nio.file.NoSuchFileException: " + request)),
                CommandLine.run(Operation.GENERATE, request));
    }

    /**
     * A machine whose marker names no enum of reasons is reported in one line, which says what to write and where, and
     * nothing is generated. Its policy gives a text, which javac would refuse and the generator does not read.
     */
    @Test
    void reportsAMachineWithoutAReasonEnumInOneLine() throws IOException {
        Map<TypeName, String> sources = new LinkedHashMap<>(ORIGINALS);
        sources.put(Fx.DOCS, """
                package fx;
                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                @GenerateGraphApi
                @DocsGraph.StatePolicy(state = DocStatus.DRAFT, otherwise = "a draft is published")
                public interface Docs extends Machine<Doc, DocStatus, DocTransition> {}
                """);
        Path request = request(SourceFiles.classpath(), sources);

        assertEquals(new CommandLine(1, List.of(), List.of("graphmaquina: generate failed for " + request + ": ["
                + DiagnosticCode.SG601 + "] the machine fx.Docs names no enum of rejection reasons: write"
                + " @GenerateGraphApi(reasons = ...) (at originals/fx/Docs.java:4:1)")),
                CommandLine.run(Operation.GENERATE, request));
        assertFalse(Files.exists(bootstrap()));
    }

    @Test
    void namesTheExportAmongTheOperationsItAccepts() throws IOException {
        Invocation unknown = run(Operation.EXPORT, request());

        assertEquals(2, unknown.exitCode(), unknown.errors());
        assertTrue(unknown.errors().contains(
                "expected one of generate, prepare-compile, complete-compile, export-dot, list-exports"),
                unknown.errors());
        assertTrue(unknown.errors().contains(
                "<generate|prepare-compile|complete-compile|export-dot|list-exports> --request <file>"),
                unknown.errors());
    }

    @Test
    void reportsAnExportOfAClassOutputThatPublishesNoIndex() throws IOException {
        Path classes = Files.createDirectories(Folder.CLASSES.in(directory));
        Path request = RequestFile.EXPORT.in(directory);
        ManifestCodec.writeExportRequest(request,
                new ExportRequest(classes, List.of(classes), directory.resolve("dot")));

        Invocation invocation = run(Operation.EXPORT_DOT, request);

        assertEquals(1, invocation.exitCode(), invocation.errors());
        assertTrue(invocation.errors().contains("graphmaquina: export-dot failed for " + request + ": ["
                + DiagnosticCode.SG602 + "] the compilation whose classes are in " + classes
                + " publishes no StateGraph index at " + OutputFile.PUBLISHED_INDEX.in(classes)), invocation.errors());
        assertFalse(Files.exists(directory.resolve("dot")));
    }

    @Test
    void reportsARequestItCannotRead() throws IOException {
        Path corrupt = directory.resolve("corrupt-request.json");
        Files.writeString(corrupt, "{\"projectDirectory\": \"" + directory + "\"}", StandardCharsets.UTF_8);

        Invocation invocation = run(Operation.PREPARE_COMPILE, corrupt);

        assertEquals(1, invocation.exitCode(), invocation.errors());
        assertTrue(invocation.errors().contains(Operation.PREPARE_COMPILE.toString()), invocation.errors());
        assertTrue(invocation.errors().contains(corrupt.toString()), invocation.errors());
        assertTrue(invocation.errors().contains(DiagnosticCode.SG602.name()), invocation.errors());
    }

    @Test
    void reportsACompilationItCannotPrepare() throws IOException {
        Path request = request();

        Invocation invocation = run(Operation.PREPARE_COMPILE, request);

        assertEquals(1, invocation.exitCode(), invocation.errors());
        assertTrue(invocation.errors().contains(Operation.PREPARE_COMPILE.toString()), invocation.errors());
        assertTrue(invocation.errors().contains(request.toString()), invocation.errors());
        assertTrue(invocation.errors().contains(DiagnosticCode.SG602.name()), invocation.errors());
    }

    /**
     * A dependency's index that escapes an unpaired surrogate is refused as the generation reads it, naming the
     * classpath entry that carries it, before anything is written: no manifest, and no temporary one, is left.
     */
    @Test
    void refusesADependencyIndexWithAnUnpairedSurrogateNamingItsEntry() throws IOException {
        Path dependency = directory.resolve("dependency-classes");
        Path published = OutputFile.PUBLISHED_INDEX.in(dependency);
        Files.createDirectories(published.getParent());
        Files.writeString(published, ProducerJars.UNPAIRED_SURROGATE_INDEX,
                StandardCharsets.US_ASCII);
        List<Path> classpath = new ArrayList<>(SourceFiles.classpath());
        classpath.add(dependency);

        Invocation invocation = run(Operation.GENERATE, request(classpath));

        assertEquals(1, invocation.exitCode(), invocation.errors());
        assertTrue(invocation.errors().contains(DiagnosticCode.SG602.name())
                && invocation.errors().contains("the StateGraph export index"
                        + " published by " + dependency + " cannot be read"), invocation.errors());
        assertTrue(invocation.errors().contains("an unpaired surrogate \\ud800 at path $.annotationTypes[0]"),
                invocation.errors());
        try (Stream<Path> files = Files.list(Files.createDirectories(Folder.WORK.in(directory)))) {
            assertEquals(List.of(), files.map((Path file) -> file.getFileName().toString()).toList());
        }
    }

    /**
     * A host named {@code fx.My$Host} gets the top-level references container {@code fx.My$HostRefs}, whose binaries
     * start like those of the application class {@code fx.My} of {@code My.java}, which no inventory, manifest or
     * processor inventory names. After a cycle whose javac failed, the next preparation retires the class files of
     * the units the generation owned, and leaves those of {@code fx.My} and its nested class alone.
     */
    @Test
    void keepsTheClassFilesOfAnApplicationClassNamedLikeThePrefixOfAGeneratedType() throws IOException {
        Map<TypeName, String> sources = new LinkedHashMap<>(ORIGINALS);
        sources.put(new TypeName("fx.My"), """
                package fx;
                public class My {
                    public static class Nested { }
                }
                """);
        sources.put(new TypeName("fx.My$Host"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphAction;
                public class My$Host {
                    @GraphAction
                    public static Doc publish(Doc doc) { return doc; }
                }
                """);
        Path request = request(SourceFiles.classpath(), sources);
        Path classes = Folder.CLASSES.in(directory);
        assertEquals(0, run(Operation.GENERATE, request).exitCode());
        assertEquals(0, run(Operation.PREPARE_COMPILE, request).exitCode());
        compile();
        writeProvisionalIndex();
        writeProcessorInventory();
        assertEquals(0, run(Operation.COMPLETE_COMPILE, request).exitCode());
        assertEquals(0, run(Operation.GENERATE, request).exitCode());
        assertEquals(0, run(Operation.PREPARE_COMPILE, request).exitCode());
        compile();
        byte[] application = Files.readAllBytes(classes.resolve("fx/My.class"));
        byte[] nested = Files.readAllBytes(classes.resolve("fx/My$Nested.class"));
        assertTrue(Files.isRegularFile(classes.resolve("fx/My$HostRefs.class")));

        assertEquals(0, run(Operation.GENERATE, request).exitCode());
        Invocation prepared = run(Operation.PREPARE_COMPILE, request);

        assertEquals(0, prepared.exitCode(), prepared.errors());
        assertArrayEquals(application, Files.readAllBytes(classes.resolve("fx/My.class")));
        assertArrayEquals(nested, Files.readAllBytes(classes.resolve("fx/My$Nested.class")));
        assertFalse(Files.exists(classes.resolve("fx/My$HostRefs.class")));
    }

    /**
     * A wrapped failure says what the tool was doing in its own message and what went wrong in its cause, so
     * the line the build prints carries the whole chain and not only the outermost sentence.
     */
    @Test
    void describesEveryCauseOfAWrappedFailure() {
        String described = CodegenMain.describe(new UncheckedIOException("cannot read the original sources",
                new IOException("classes/fx is a directory",
                        new CodegenException(DiagnosticCode.SG603,
                                "the inventory claims a file it does not own"))));

        assertEquals("java.io.UncheckedIOException: cannot read the original sources"
                + ": java.io.IOException: classes/fx is a directory"
                + ": [" + DiagnosticCode.SG603 + "] the inventory claims a file it does not own", described);
    }

    /** A diagnostic anchored to an original source carries that anchor onto the line the build prints. */
    @Test
    void describesTheSourceLocationADiagnosticIsAnchoredTo() {
        String described = CodegenMain.describe(new CodegenException(DiagnosticCode.SG601,
                "the type Status is ambiguous between a.Status and b.Status",
                new SourceLocation(new SourcePath("src/fx/Docs.java"), 8, 1)));

        assertEquals("[" + DiagnosticCode.SG601
                + "] the type Status is ambiguous between a.Status and b.Status (at src/fx/Docs.java:8:1)",
                described);
    }

    /**
     * An {@link Error} the JVM raises while an operation runs, here because the runtime carries no
     * {@code jdk.compiler}, is reported like any other failure: one line naming the operation, the request and
     * the cause, and status 1, never a bare stack trace.
     */
    @Test
    void reportsAnErrorTheJvmRaisesLikeAnyOtherFailure() throws IOException {
        Path request = request();

        Invocation invocation = launch(List.of("--limit-modules", "java.se"), Operation.GENERATE.over(request));

        assertEquals(1, invocation.exitCode(), invocation.errors());
        assertTrue(invocation.errors().startsWith("graphmaquina: generate failed for " + request
                + ": java.lang.NoClassDefFoundError: com/sun/source/"), invocation.errors());
        assertEquals(1, invocation.errors().strip().lines().count(), invocation.errors());
    }

    @Test
    void describesACyclicCauseChainWithoutRepeatingIt() throws IOException, InterruptedException {
        Path output = directory.resolve("cyclic-cause.log");
        Process process = java(List.of("-Xmx32m"), CyclicCause.class.getName(), List.of())
                .redirectOutput(output.toFile()).start();
        try {
            assertTrue(process.waitFor(5, TimeUnit.SECONDS), "describing a cyclic cause must terminate");
            assertEquals(0, process.exitValue(), Files.readString(output));
            assertEquals("java.lang.RuntimeException: outer: java.lang.RuntimeException: inner",
                    Files.readString(output).strip());
        } finally {
            process.destroyForcibly();
        }
    }

    /** Runs an intentionally cyclic exception in a bounded JVM so a regression cannot exhaust the test JVM. */
    public static final class CyclicCause {
        public static void main(String[] args) {
            RuntimeException outer = new RuntimeException("outer");
            RuntimeException inner = new RuntimeException("inner", outer);
            outer.initCause(inner);
            System.out.println(CodegenMain.describe(outer));
        }
    }

    /** Writes the fixture and the request file the tool reads, and returns the path of that file. */
    private Path request() throws IOException {
        return request(SourceFiles.classpath());
    }

    /** The same, over {@code classpath}. */
    private Path request(List<Path> classpath) throws IOException {
        return request(classpath, ORIGINALS);
    }

    /** The same, with {@code sources} as the fixture. */
    private Path request(List<Path> classpath, Map<TypeName, String> sources) throws IOException {
        SourceFiles.write(Folder.ORIGINALS.in(directory), sources);
        GenerationRequest request = new GenerationRequest(directory, List.of(Folder.ORIGINALS.in(directory)), classpath,
                bootstrap(), Folder.PROCESSOR.in(directory), Folder.CLASSES.in(directory),
                Folder.WORK.in(directory), Fx.COMPILATION);
        Path file = RequestFile.GENERATION.in(directory);
        ManifestCodec.writeRequest(file, request);
        return file;
    }

    /**
     * Runs {@code operation} over {@code request} in a new JVM, of the same runtime and with the same class path as
     * the one the test itself runs on.
     */
    private Invocation run(Operation operation, Path request) {
        return launch(operation.over(request));
    }

    private Invocation launch(List<String> arguments) {
        return launch(List.of(), arguments);
    }

    /**
     * A new JVM, of the same runtime and with the same class path as the one the test itself runs on, that runs the
     * class {@code main} and writes its errors where it writes its output.
     */
    private static ProcessBuilder java(List<String> jvmOptions, String main, List<String> arguments) {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.addAll(jvmOptions);
        command.addAll(List.of("-cp", SourceFiles.classpathText(), main));
        command.addAll(arguments);
        return new ProcessBuilder(command).redirectErrorStream(true);
    }

    /** Runs the tool with {@code jvmOptions} given to the JVM that runs it, ahead of its own arguments. */
    private Invocation launch(List<String> jvmOptions, List<String> arguments) {
        try {
            Process process = java(jvmOptions, MAIN, arguments).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return new Invocation(process.waitFor(), output);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(failure);
        }
    }

    /** Compiles the originals with the generated bootstrap, which is what javac does between the two steps. */
    private void compile() {
        List<Path> files = new ArrayList<>(javaFiles(Folder.ORIGINALS.in(directory)));
        files.addAll(javaFiles(bootstrap()));
        SourceFiles.Compilation compilation =
                SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
    }

    /**
     * Writes, in place of the processor, the provisional index it leaves behind for the completion step to promote,
     * and returns its bytes.
     */
    private byte[] writeProvisionalIndex() throws IOException {
        Path pending = OutputFile.PENDING_INDEX.in(Folder.CLASSES.in(directory));
        Files.createDirectories(pending.getParent());
        ManifestCodec.writeExports(pending, new ExportIndex(2, ToolVersion.current(), Fx.COMPILATION,
                new GenerationModel(List.of(), List.of()), List.of()));
        return Files.readAllBytes(pending);
    }

    /** The processor's own inventory, empty here because this compilation ran no annotation processor. */
    private void writeProcessorInventory() throws IOException {
        CompileManifest manifest =
                ManifestCodec.readCompile(OutputFile.ANNOTATION_MANIFEST.in(Folder.WORK.in(directory)));
        Files.writeString(manifest.processorInventory(), "{\n  \"schemaVersion\": 2,\n  \"generatedTypes\": []\n}\n",
                StandardCharsets.UTF_8);
    }

    /** Where the generated sources go, as a build plugin names the directory. */
    private Path bootstrap() {
        return directory.resolve("bootstrap");
    }

    private static List<Path> javaFiles(Path root) {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(SourceFiles.SUFFIX))
                    .sorted().toList();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * The sources {@link #request()} writes and names: an entity with one property, its two enums, the machine over
     * them and an action host.
     */
    private static final Map<TypeName, String> ORIGINALS = originals();

    private static Map<TypeName, String> originals() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(Fx.DOC_STATUS, FxSources.DOC_STATUS);
        sources.put(Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION);
        sources.put(Fx.DOC, """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                public class Doc {
                    @GraphProperty
                    private DocStatus status;
                    public DocStatus status() { return status; }
                    public void setStatus(DocStatus next) { this.status = next; }
                }
                """);
        sources.put(Fx.DOCS, FxSources.DOCS);
        sources.put(Fx.DOC_ACTIONS, FxSources.DOC_ACTIONS);
        return Map.copyOf(sources);
    }
}
