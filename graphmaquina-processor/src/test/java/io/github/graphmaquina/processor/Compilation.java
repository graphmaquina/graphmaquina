package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.GenerationResult;
import io.github.graphmaquina.codegen.StateGraphCodegen;
import io.github.graphmaquina.codegen.name.BinaryName;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.output.CompilationOutputs;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import lombok.SneakyThrows;

/**
 * Runs the two stages of a consumer build over a fixture: the pre-javac generator first, then javac with the
 * processor and the manifest the generator wrote.
 *
 * <p>Every stage works on real files, laid out the way a build does: {@code originals/} holds the fixture,
 * {@code bootstrap/} the sources the generator emits, {@code processor/} the ones the processor emits,
 * {@code classes/} the compiled result and {@code work/} the manifest and the inventories. Compilation uses the
 * project's own strict options, {@code -Xlint:all,-serial -Werror}, so a fixture that only compiles under laxer rules
 * is a failure here; {@link #compileAllowingWarnings} alone leaves {@code -Werror} out, for a build that does.</p>
 */
final class Compilation {

    /** The option that has javac run no annotation processor. */
    static final String NO_PROCESSING = "-proc:none";

    /** The option of javac that runs the annotation processors and compiles nothing. */
    static final String ONLY_PROCESSING = "-proc:only";

    /** The option of javac that compiles, unprocessed, the sources it finds on the source path. */
    static final String IMPLICIT_CLASSES = "-implicit:class";

    /** The option of javac that fails a compilation with a warning. */
    private static final String FAIL_ON_WARNINGS = "-Werror";

    /** The options of javac that make an error of every warning the project does not accept. */
    static final List<String> STRICT = List.of("-Xlint:all,-serial", FAIL_ON_WARNINGS);

    /** How javac words its refusal of a name it does not resolve. */
    static final String CANNOT_FIND_SYMBOL = "cannot find symbol";

    private static final String COMPILATION_ID = "fx:test:main";

    /**
     * The one directory under the system's temporary directory that holds every directory this JVM hands out,
     * removed with everything in it when the JVM shuts down. A JVM killed outright runs no shutdown hook, so it
     * leaves this one directory behind.
     */
    private static final Path TEMPORARY_ROOT = temporaryRoot();

    /** What the name of a source file ends with. */
    static final String SOURCE_SUFFIX = ".java";

    /** The directory of the class output, in that of a compilation. */
    static final Path CLASSES = Path.of("classes");

    /** Where a diagnostic is anchored: the name of the file and the line in it. */
    record Location(Path file, long line) { }

    /** One prepared fixture: the request the generator ran for and what it produced, manifest included. */
    record Prepared(GenerationRequest request, GenerationResult generation) { }

    /**
     * What a compilation produced: whether it succeeded, its diagnostics, the processor's source output and a loader
     * over the classes.
     */
    record Result(boolean success, List<Diagnostic<? extends JavaFileObject>> diagnostics, Path output,
            ClassLoader classes) {

        List<String> errors() {
            List<String> errors = new ArrayList<>();
            for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics) {
                if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                    errors.add(diagnostic.getMessage(null));
                }
            }
            return errors;
        }

        /** The messages of the errors that carry a code of this tool, whichever it is: javac's own carry none. */
        List<String> codedErrors() {
            return errors().stream().filter((String error) -> error.contains("[SG")).toList();
        }

        /** The errors that carry {@code code}, in the order javac reported them. */
        List<Diagnostic<? extends JavaFileObject>> diagnostics(DiagnosticCode code) {
            List<Diagnostic<? extends JavaFileObject>> errors = new ArrayList<>();
            for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics) {
                if (isError(diagnostic, code)) {
                    errors.add(diagnostic);
                }
            }
            return errors;
        }

        /** Whether one error carries {@code code} and has every one of {@code messageTexts} in its message. */
        boolean hasError(DiagnosticCode code, String... messageTexts) {
            return diagnostics(code).stream().anyMatch((Diagnostic<? extends JavaFileObject> error) ->
                    Stream.of(messageTexts).allMatch(error.getMessage(null)::contains));
        }

        long countError(DiagnosticCode code) {
            return diagnostics(code).size();
        }

        /** Line of the first error carrying the code, or -1. */
        long lineOf(DiagnosticCode code) {
            List<Diagnostic<? extends JavaFileObject>> errors = diagnostics(code);
            return errors.isEmpty() ? -1 : errors.get(0).getLineNumber();
        }

        /** Where the first error carrying the code is anchored; empty without such an error or without a source. */
        Optional<Location> locationOf(DiagnosticCode code) {
            return diagnostics(code).stream().findFirst()
                    .filter((Diagnostic<? extends JavaFileObject> error) -> error.getSource() != null)
                    .map((Diagnostic<? extends JavaFileObject> error) ->
                            new Location(fileName(error.getSource()), error.getLineNumber()));
        }

        /**
         * Every diagnostic, in the order javac reported it, as its kind, the name of the file it is anchored in, its
         * line and column, and its message: what a test pins when the order and the anchors matter.
         */
        List<String> located() {
            List<String> located = new ArrayList<>();
            for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics) {
                String file = diagnostic.getSource() == null ? "-" : fileName(diagnostic.getSource()).toString();
                located.add(diagnostic.getKind() + " " + file + ":" + diagnostic.getLineNumber() + ":"
                        + diagnostic.getColumnNumber() + " " + diagnostic.getMessage(null));
            }
            return located;
        }

        String describe() {
            StringBuilder text = new StringBuilder();
            for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics) {
                text.append(diagnostic.getKind()).append(' ').append(diagnostic.getLineNumber()).append(": ")
                        .append(diagnostic.getMessage(null)).append('\n');
            }
            return text.toString();
        }

        boolean hasGenerated(TypeName type) {
            return Files.exists(sourceFile(output, type));
        }

        String generated(TypeName type) {
            try {
                return Files.readString(sourceFile(output, type), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IllegalStateException("no generated source for " + type
                        + "; diagnostics:\n" + describe(), e);
            }
        }

        /**
         * The source of the companion {@code companion} before its {@code structure()}, which repeats the
         * declarations {@code graph(...)} makes: what a count of the declarations of the graph reads.
         */
        String beforeStructure(TypeName companion) {
            String source = generated(companion);
            int structure = CompanionMembers.structureIndex(source);
            return structure < 0 ? source : source.substring(0, source.lastIndexOf("/**", structure));
        }

        /**
         * The class of {@code type}, a top-level type. Every class comes from the same loader, so reflection over two
         * generated types sees one identity per type.
         */
        Class<?> load(TypeName type) {
            return load(new BinaryName(type.value()));
        }

        /** The class named {@code name}, which a nested type needs, from the same loader. */
        @SneakyThrows
        Class<?> load(BinaryName name) {
            return classes.loadClass(name.value());
        }

        /** What the static {@code run()} of {@code type} returns, which is how a fixture says what happened in it. */
        Object run(TypeName type) throws ReflectiveOperationException {
            return Compilation.run(load(type));
        }
    }

    private Compilation() { }

    private static Path fileName(JavaFileObject source) {
        return Path.of(source.toUri()).getFileName();
    }

    /** Whether {@code diagnostic} is an error that carries {@code code}. */
    static boolean isError(Diagnostic<? extends JavaFileObject> diagnostic, DiagnosticCode code) {
        return diagnostic.getKind() == Diagnostic.Kind.ERROR && diagnostic.getMessage(null).contains("[" + code + "]");
    }

    /** What the static {@code run()} of {@code type} returns, for a class of a loader of the test's own. */
    static Object run(Class<?> type) throws ReflectiveOperationException {
        return type.getMethod("run").invoke(null);
    }

    /** The option that has javac run the processors {@code types} and no other, in that order. */
    static List<String> processors(Class<?>... types) {
        List<String> names = new ArrayList<>();
        for (Class<?> type : types) {
            names.add(type.getName());
        }
        return List.of("-processor", String.join(",", names));
    }

    /** The option that has javac, or javadoc, read the classes of {@code entries}, in that order. */
    static List<String> classpathOption(List<Path> entries) {
        return List.of("-classpath", joined(entries));
    }

    /** The option that has javac look in {@code roots}, in that order, for a source it was not given. */
    static List<String> sourcePathOption(List<Path> roots) {
        return List.of("-sourcepath", joined(roots));
    }

    /** The option that has javac write its classes, or javadoc its pages, in {@code directory}. */
    static List<String> outputOption(Path directory) {
        return List.of("-d", directory.toString());
    }

    /** The option that has javac write the sources its processors generate in {@code directory}. */
    static List<String> generatedSourcesOption(Path directory) {
        return List.of("-s", directory.toString());
    }

    /** The option that has javac, or javadoc, read the sources in {@code encoding}. */
    static List<String> encodingOption(Charset encoding) {
        return List.of("-encoding", encoding.name());
    }

    /** The option that has javac compile for the Java of {@code release}. */
    static List<String> releaseOption(int release) {
        return List.of("--release", String.valueOf(release));
    }

    private static String joined(List<Path> paths) {
        return paths.stream().map(Path::toString).collect(Collectors.joining(File.pathSeparator));
    }

    /**
     * Compiles {@code files} into {@code classes} by plain javac with the options {@code extra} and answers its exit
     * status: no annotation processor runs, although the test's class path holds one.
     */
    static int compileUnprocessed(List<Path> files, Path classes, List<String> extra) {
        List<String> arguments = new ArrayList<>(outputOption(classes));
        arguments.add(NO_PROCESSING);
        arguments.addAll(extra);
        files.forEach((Path file) -> arguments.add(file.toString()));
        return ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(new String[0]));
    }

    /**
     * Materializes {@code sources} under a fresh temporary project and runs the generator over them.
     * {@code sources} maps the name of each top-level type to its source text.
     */
    static Prepared prepare(Map<TypeName, String> sources) {
        return prepare(sources, List.of());
    }

    /**
     * The same, with {@code extraClasspath} appended to the classpath of the request. The entries reach the
     * generator, which reads the indexes their producers published, and javac, which compiles against their
     * classes: a dependency a build puts on one of the two only is a dependency of neither stage.
     */
    static Prepared prepare(Map<TypeName, String> sources, List<Path> extraClasspath) {
        return prepare(temporaryDirectory(), sources, extraClasspath);
    }

    /**
     * The same, in a project directory a test chooses, so consecutive generations and compilations land in the
     * very same outputs a developer's build reuses. The originals are replaced wholesale, which is what editing
     * a source tree does; everything the two stages produced before is left for the lifecycle to retire.
     */
    static Prepared prepare(Path project, Map<TypeName, String> sources) {
        return prepare(project, sources, List.of());
    }

    /**
     * The same, for a compilation whose sources are written and read in {@code encoding}: the request names it, so
     * the generator reads and writes the sources in it, and javac is given it as {@code -encoding}, so it reads them
     * and its {@code Filer} writes what the processor generates in it too.
     */
    static Prepared prepare(Map<TypeName, String> sources, Charset encoding) {
        return prepare(temporaryDirectory(), sources, List.of(), encoding);
    }

    private static Prepared prepare(Path project, Map<TypeName, String> sources, List<Path> extraClasspath) {
        return prepare(project, sources, extraClasspath, GenerationRequest.DEFAULT_ENCODING);
    }

    /**
     * The same, for a compilation at {@code release}: the generator parses the sources at that release, so a fixture
     * may use its syntax. javac takes the release from the options a test compiles with.
     */
    @SneakyThrows
    static Prepared prepare(Map<TypeName, String> sources, int release) {
        GenerationRequest request = materialize(temporaryDirectory(), sources, List.of(), release,
                GenerationRequest.DEFAULT_ENCODING);
        return new Prepared(request, StateGraphCodegen.generate(request));
    }

    @SneakyThrows
    private static Prepared prepare(Path project, Map<TypeName, String> sources, List<Path> extraClasspath,
            Charset encoding) {
        GenerationRequest request = materialize(project, sources, extraClasspath, GenerationRequest.DEFAULT_RELEASE,
                encoding);
        return new Prepared(request, StateGraphCodegen.generate(request));
    }

    /** Compiles the originals and the generated bootstrap of {@code prepared} with the processor. */
    static Result compilePrepared(Prepared prepared) {
        return compilePrepared(prepared, List.of());
    }

    /**
     * Compiles {@code prepared} with {@code extra} appended to the standard options, so a test can replace the
     * processor javac runs. The build's own lifecycle runs around javac: {@code prepare} retires what the
     * previous cycle owned before the compiler starts, and {@code complete} publishes the index and the
     * inventory only when javac succeeded, exactly as the Gradle and Maven plugins drive it.
     */
    @SneakyThrows
    static Result compilePrepared(Prepared prepared, List<String> extra) {
        CompilationOutputs.prepare(prepared.request());
        return completed(prepared, compileWithoutLifecycle(prepared, extra));
    }

    /** Compiles {@code prepared} as a build that does not fail on javac's warnings does, which are the same ones. */
    @SneakyThrows
    static Result compileAllowingWarnings(Prepared prepared) {
        CompilationOutputs.prepare(prepared.request());
        List<String> options = options(prepared);
        options.remove(FAIL_ON_WARNINGS);
        return completed(prepared, run(sources(prepared), options, prepared.request()));
    }

    /** {@code result}, that of a compilation of {@code prepared}, which is completed first when it succeeded. */
    private static Result completed(Prepared prepared, Result result) throws IOException {
        if (result.success()) {
            CompilationOutputs.complete(prepared.request());
        }
        return result;
    }

    /**
     * Compiles {@code prepared} without that lifecycle, for a test whose compilation is not one a build would
     * prepare and complete: one that replaces the StateGraph processor with a test processor of its own, so
     * nothing publishes an index, or one that corrupts the manifest after the generator wrote it.
     */
    static Result compileWithoutLifecycle(Prepared prepared, List<String> extra) {
        List<String> options = options(prepared);
        options.addAll(extra);
        return run(sources(prepared), options, prepared.request());
    }

    /** The originals and the bootstrap of {@code prepared}. */
    private static List<Path> sources(Prepared prepared) {
        List<Path> files = new ArrayList<>(javaFiles(prepared.request().sources().get(0)));
        files.addAll(javaFiles(prepared.request().sourcesOutput()));
        return files;
    }

    /** The options javac compiles {@code prepared} with, in a list the caller may change. */
    private static List<String> options(Prepared prepared) {
        List<String> options = standardOptions(prepared.request());
        options.add(manifestOption(prepared));
        return options;
    }

    /**
     * Prepares the outputs of {@code prepared} and runs javac the way a build that hands it only some sources
     * does: the originals named by {@code explicit} and the generated bootstrap are given to javac, and every
     * other original is left to the source path, from which javac compiles, under {@code -implicit:class}, the
     * ones the compilation needs, without processing them. Completion does not run: the test observes what javac
     * and the processor did.
     */
    static Result compileWithImplicitSources(Prepared prepared, List<TypeName> explicit) {
        return compileWithSourcePath(prepared, explicit, List.of(IMPLICIT_CLASSES));
    }

    /**
     * Prepares the outputs of {@code prepared} and runs javac the way Maven's compiler plugin does: the originals
     * named by {@code listed} and the generated bootstrap are given to javac, the source path holds the originals
     * and the bootstrap, and no {@code -implicit} policy is set. Any other file under the originals stands for one
     * the build leaves out of the compilation. Should javac read such a file, it reports what is wrong in it, or
     * else warns that it compiled a file no processor saw, which {@code -Werror} turns into a failure. Completion
     * does not run.
     */
    static Result compileWithSourcePath(Prepared prepared, List<TypeName> listed) {
        return compileWithSourcePath(prepared, listed, List.of());
    }

    /**
     * Prepares the outputs of {@code prepared}, then runs javac over {@code explicit} and the bootstrap, with the
     * source path and then {@code extra}.
     */
    @SneakyThrows
    private static Result compileWithSourcePath(Prepared prepared, List<TypeName> explicit, List<String> extra) {
        GenerationRequest request = prepared.request();
        CompilationOutputs.prepare(request);
        Path originals = request.sources().get(0);
        List<Path> files = new ArrayList<>();
        for (TypeName type : explicit) {
            files.add(sourceFile(originals, type));
        }
        files.addAll(javaFiles(request.sourcesOutput()));
        List<String> options = new ArrayList<>(standardOptions(request));
        options.add(manifestOption(prepared));
        options.addAll(sourcePathOption(List.of(originals, request.sourcesOutput())));
        options.addAll(extra);
        return run(files, options, request);
    }

    /** Prepares {@code sources} and compiles them, which is what a consumer build does. */
    static Result compileTyped(Map<TypeName, String> sources) {
        return compilePrepared(prepare(sources));
    }

    /** The same, over a classpath that also carries {@code extraClasspath}. */
    static Result compileTyped(Map<TypeName, String> sources, List<Path> extraClasspath) {
        return compilePrepared(prepare(sources, extraClasspath));
    }

    /**
     * Compiles {@code sources} with the processor but without any generated bootstrap and without a manifest
     * option, so a test can observe what the processor reports when it has no manifest at all.
     */
    static Result compileRaw(Map<TypeName, String> sources, List<String> extra) {
        GenerationRequest request = materialize(temporaryDirectory(), sources, List.of(),
                GenerationRequest.DEFAULT_RELEASE, GenerationRequest.DEFAULT_ENCODING);
        List<String> options = new ArrayList<>(standardOptions(request));
        options.addAll(extra);
        return run(javaFiles(request.sources().get(0)), options, request);
    }

    /**
     * Writes {@code sources} under {@code project} in {@code encoding} and describes the compilation they belong
     * to, which reads them in that encoding at {@code release}.
     */
    @SneakyThrows
    private static GenerationRequest materialize(Path project, Map<TypeName, String> sources,
            List<Path> extraClasspath, int release, Charset encoding) {
        Path originals = write(project.resolve("originals"), sources, encoding);
        List<Path> classpath = new ArrayList<>(classpath());
        classpath.addAll(extraClasspath);
        return new GenerationRequest(project, List.of(originals), List.copyOf(classpath),
                project.resolve("bootstrap"), project.resolve("processor"), project.resolve(CLASSES),
                project.resolve("work"), new CompilationId(COMPILATION_ID), release, encoding);
    }

    /**
     * Where the source of {@code type}, a top-level type, stands below {@code root}. The path is written here and not
     * asked of the library, whose own files the tests look for.
     */
    static Path sourceFile(Path root, TypeName type) {
        return root.resolve(type.value().replace('.', File.separatorChar) + SOURCE_SUFFIX);
    }

    /**
     * A new empty directory under {@link #TEMPORARY_ROOT}, so it lasts as long as this JVM: a test's compilations
     * and their classes stay readable for as long as the test uses them, and they go with the root.
     */
    @SneakyThrows
    static Path temporaryDirectory() {
        return Files.createTempDirectory(TEMPORARY_ROOT, null);
    }

    /** Creates {@link #TEMPORARY_ROOT} and has it removed when the JVM exits. */
    @SneakyThrows
    private static Path temporaryRoot() {
        Path root = Files.createTempDirectory("graphmaquina-processor-");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> removeAtExit(root)));
        return root;
    }

    /** Removes {@code root}; what cannot be removed stays where it is, and the standard error says so. */
    private static void removeAtExit(Path root) {
        try {
            deleteRecursively(root);
        } catch (IOException | UncheckedIOException e) {
            System.err.println("could not remove the temporary directory " + root + ": " + e);
        }
    }

    /**
     * Runs javac over {@code prepared} once more, without the build's lifecycle and with the class output of the
     * previous run on its classpath, which is what an IDE or a plain rerun of javac over the same directories
     * does: nothing retires what the previous compilation produced.
     */
    static Result recompileWithoutLifecycle(Prepared prepared) {
        GenerationRequest request = prepared.request();
        List<Path> files = new ArrayList<>(javaFiles(request.sources().get(0)));
        files.addAll(javaFiles(request.sourcesOutput()));
        List<String> options = new ArrayList<>(standardOptions(request, List.of(request.classesOutput())));
        options.add(manifestOption(prepared));
        return run(files, options, request);
    }

    /** The option that names the manifest the generator wrote for {@code prepared}. */
    static String manifestOption(Prepared prepared) {
        return manifestOption(prepared.generation().annotationManifest().toString());
    }

    /** The same option, naming the manifest by {@code pathText}, which need not be the text of a path. */
    static String manifestOption(String pathText) {
        return "-Agraphmaquina.annotationManifest=" + pathText;
    }

    /** javac compiles against the very classpath the request names, so both stages see one set of dependencies. */
    private static List<String> standardOptions(GenerationRequest request) {
        return standardOptions(request, List.of());
    }

    /** The same, with {@code extraClasspath} after the request's own classpath, for javac alone. */
    private static List<String> standardOptions(GenerationRequest request, List<Path> extraClasspath) {
        List<Path> entries = new ArrayList<>(request.classpath());
        entries.addAll(extraClasspath);
        List<String> options = new ArrayList<>(processors(StateGraphProcessor.class));
        options.addAll(classpathOption(entries));
        options.addAll(outputOption(request.classesOutput()));
        options.addAll(generatedSourcesOption(request.processorSourcesOutput()));
        options.addAll(encodingOption(request.encoding()));
        options.addAll(STRICT);
        return options;
    }

    @SneakyThrows
    private static Result run(List<Path> files, List<String> options, GenerationRequest request) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> collector = new DiagnosticCollector<>();
        Path classes = Files.createDirectories(request.classesOutput());
        Path generated = Files.createDirectories(request.processorSourcesOutput());
        try (StandardJavaFileManager manager = compiler.getStandardFileManager(collector, null,
                request.encoding())) {
            manager.setLocationFromPaths(StandardLocation.CLASS_OUTPUT, List.of(classes));
            manager.setLocationFromPaths(StandardLocation.SOURCE_OUTPUT, List.of(generated));
            boolean success = Boolean.TRUE.equals(compiler.getTask(null, manager, collector, options, null,
                    manager.getJavaFileObjectsFromPaths(files)).call());
            URL[] urls = {classes.toUri().toURL()};
            return new Result(success, collector.getDiagnostics(), generated,
                    new URLClassLoader(urls, Compilation.class.getClassLoader()));
        }
    }

    /**
     * Writes each source at the package path its qualified name implies, in {@code encoding}, and returns
     * {@code root}, which is emptied first: a source a test no longer declares must be gone, as it is after an edit.
     */
    private static Path write(Path root, Map<TypeName, String> sources, Charset encoding) throws IOException {
        deleteRecursively(root);
        Files.createDirectories(root);
        for (Map.Entry<TypeName, String> source : sources.entrySet()) {
            Path file = sourceFile(root, source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue(), encoding);
        }
        return root;
    }

    /** Removes {@code root} and everything below it, deepest entry first; an absent root is nothing to do. */
    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path entry : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(entry);
            }
        }
    }

    /** Every {@code .java} file under {@code root}, in a stable order; an absent root contributes nothing. */
    @SneakyThrows
    static List<Path> javaFiles(Path root) {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(SOURCE_SUFFIX))
                    .sorted()
                    .toList();
        }
    }

    /** The classpath of the test JVM, which is what the processor and the generator resolve against. */
    static List<Path> classpath() {
        List<Path> entries = new ArrayList<>();
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            if (!entry.isEmpty()) {
                entries.add(Path.of(entry));
            }
        }
        return List.copyOf(entries);
    }
}
