package io.github.graphmaquina.maven;

import lombok.NonNull;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DependencyResolutionRequiredException;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.lifecycle.DefaultLifecycles;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;
import org.apache.maven.toolchain.Toolchain;
import org.apache.maven.toolchain.ToolchainManager;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What every StateGraph goal shares: the request of one compilation, the Java executable the generator runs
 * under, the classpath it runs over and the process that carries it.
 *
 * <p>The generator is never loaded into the plugin's realm. It runs as a separate process over the artifacts
 * this plugin itself declares — {@code graphmaquina-codegen} and what that pulls in — never over the dependencies
 * of the project being built, and its command line is fixed: {@code <operation> --request <file>}. Status
 * {@code 0} means the operation completed; any other status fails the build with what the generator reported on
 * its error stream, because a build that continued would compile against the vocabulary of a previous run. The
 * export is the one operation that reads the project's classes: its request names the project's runtime classpath,
 * which the generator loads the machines from in a class loader of its own, inside that separate process.</p>
 *
 * <p>The request is serialized by {@code RequestDocument}, and {@code GeneratorContract} holds every name this plugin
 * shares with the generator and the annotation processor.</p>
 *
 * <p>Every directory is derived from the project model — its source roots, or the {@code <compileSourceRoots>} a
 * compiler execution declares in their place, its build directory and its class output directories — so a project
 * that moved them is generated for where it actually put them. A compiler execution that writes its classes
 * anywhere but the class output of the project is refused by the generation, since the completion reads them
 * there. The parameters are injected by name from the plugin descriptor; this class declares no annotations of
 * its own.</p>
 */
public abstract class StateGraphMojo extends AbstractMojo {

    /** The name of the request file every step of one compilation reads, inside that compilation's directory. */
    private static final Path REQUEST = Path.of("request.json");

    /** The directory, under the build directory, that holds the manifests and inventories of a compilation. */
    private static final Path WORK = Path.of("graphmaquina");

    /** The request of the export, inside the compilation's directory under {@link #WORK}. */
    private static final Path EXPORT_REQUEST = Path.of("export-request.json");

    /** The directory, inside the compilation's directory under {@link #WORK}, the export writes the diagrams into. */
    private static final Path DIAGRAMS = Path.of("dot");

    /** The request of the listing of export indexes, inside the main compilation's directory under {@link #WORK}. */
    private static final Path LIST_REQUEST = Path.of("list-exports-request.json");

    /** The project this compilation belongs to; injected from {@code ${project}}. */
    private MavenProject project;

    /** The session this build runs in; injected from {@code ${session}} and read by the toolchain manager. */
    private MavenSession session;

    /** The artifacts of this plugin; injected from {@code ${plugin.artifacts}} and never the project's own. */
    private List<Artifact> pluginArtifacts;

    /** An explicit {@code java} executable for the generator; injected from {@code ${graphmaquina.javaExecutable}}. */
    private String javaExecutable;

    /** An explicit compilation identity; injected from {@code ${graphmaquina.compilationId}}. */
    private String compilationId;

    /**
     * The toolchains of the build, injected as a descriptor requirement: it both reports the {@code jdk}
     * toolchain the build selected and resolves the one a compiler execution requires for itself.
     */
    private ToolchainManager toolchainManager;

    /**
     * The lifecycles of the build, injected as a descriptor requirement: an execution of the compiler runs between the
     * preparation and the completion only when it is bound to a phase of the default one.
     */
    private DefaultLifecycles lifecycles;

    /**
     * The project this goal runs for.
     *
     * @return the project being built
     */
    protected final MavenProject project() {
        return project;
    }

    /**
     * Whether this build compiles nothing for {@code execution}, in which case the calling goal does nothing and
     * says so at info level. That is a project packaged as {@code pom}, which binds no compiler at all — the
     * parent of a multi-module build runs the executions its modules inherit from it — a compilation for which the
     * default lifecycle runs no execution of the compiler's goal, as when {@code default-compile} is bound to the phase
     * {@code none}, or to a phase of another lifecycle such as {@code pre-site}, and nothing else compiles the main
     * sources, and a compilation the build switched off the way maven-compiler-plugin skips its own goal: by
     * {@code maven.main.skip} or {@code <skipMain>} for the main one, by {@code maven.test.skip} or {@code <skip>}
     * for the test one. Nothing is generated, retired or published then, so the outputs of the previous cycle stay
     * exactly as the compiler leaves them.
     *
     * @param execution the compiler execution the calling goal belongs to
     * @return {@code true} if the calling goal must return without doing anything
     */
    final boolean skips(CompilerExecution execution) {
        String reason;
        if (new Packaging(project.getPackaging()).equals(Packaging.POM)) {
            reason = "the project is packaged as pom, which compiles no Java";
        } else if (CompilerConfiguration.idleReason(project, execution, lifecycles).isPresent()) {
            reason = CompilerConfiguration.idleReason(project, execution, lifecycles).get();
        } else {
            CompilerConfiguration compiler = compiler(execution);
            Optional<Setting> skip = compiler.skip();
            if (skip.isEmpty()) {
                return false;
            }
            reason = skip.get() + " switches the " + compiler.id() + " compilation off";
        }
        getLog().info("StateGraph skips " + compilationId(execution) + ": " + reason);
        return true;
    }

    /**
     * The request of the {@code main} compilation: the original sources of the project — the source roots javac
     * compiles, or the files of them the includes and excludes of the compiler select — its compile classpath
     * without its own class output, the directories this plugin and the compiler write into, and the release and
     * the encoding the compiler reads the sources with.
     *
     * @return the request the generator reads for the main source set
     * @throws MojoExecutionException if Maven has not resolved the compile classpath of the project, or a source
     *     root, or a directory below it, fails while it is being listed
     */
    protected final Request mainRequest() throws MojoExecutionException {
        Path build = buildDirectory();
        Path sourcesOutput = generatedSources(CompilerExecution.MAIN);
        Path processorSourcesOutput = build.resolve("generated-sources").resolve("annotations");
        Path classesOutput = absolute(Path.of(project.getBuild().getOutputDirectory()));
        CompilerConfiguration compiler = compiler(CompilerExecution.MAIN);
        return new Request(
            project.getBasedir(),
            originalSources(CompilerExecution.MAIN,
                compiler.compileSourceRoots().orElseGet(() -> paths(project.getCompileSourceRoots())), sourcesOutput,
                processorSourcesOutput),
            applicationClasspath(compileClasspathElements(), classesOutput),
            sourcesOutput,
            processorSourcesOutput,
            classesOutput,
            workDirectory(CompilerExecution.MAIN),
            compilationId(CompilerExecution.MAIN),
            compiler.release(),
            compiler.encoding(toolchainManager, session));
    }

    /**
     * The request of the {@code test} compilation. Its classpath keeps the main class output — the test
     * compilation resolves against it — and drops only the directory this compilation writes itself.
     *
     * @return the request the generator reads for the test source set
     * @throws MojoExecutionException if Maven has not resolved the test classpath of the project, or a source
     *     root, or a directory below it, fails while it is being listed
     */
    protected final Request testRequest() throws MojoExecutionException {
        Path build = buildDirectory();
        Path sourcesOutput = generatedSources(CompilerExecution.TEST);
        Path processorSourcesOutput = build.resolve("generated-test-sources").resolve("test-annotations");
        Path classesOutput = absolute(Path.of(project.getBuild().getTestOutputDirectory()));
        CompilerConfiguration compiler = compiler(CompilerExecution.TEST);
        return new Request(
            project.getBasedir(),
            originalSources(CompilerExecution.TEST,
                compiler.compileSourceRoots().orElseGet(() -> paths(project.getTestCompileSourceRoots())),
                sourcesOutput, processorSourcesOutput),
            applicationClasspath(testClasspathElements(), classesOutput),
            sourcesOutput,
            processorSourcesOutput,
            classesOutput,
            workDirectory(CompilerExecution.TEST),
            compilationId(CompilerExecution.TEST),
            compiler.release(),
            compiler.encoding(toolchainManager, session));
    }

    /**
     * Refuses to generate for a compilation the compiler is not going to run the way this request describes: in two
     * running executions of its goal that both compile the generated vocabulary, before the preparation or after the
     * completion of this compilation, under another JDK, under a release the generated vocabulary does not compile
     * with, with annotation processing off, without the annotation processor on the processor path or in the
     * {@code -processor} list javac takes, with a processor module path, with the annotation processor only on the
     * class path of a javac that would not run it, without writing its classes or past a failure of javac, writing its
     * classes without the {@code SourceFile} attribute or anywhere but the class output of the project, over source
     * roots that leave out the directory the generator writes into, over only part of the module, with includes or
     * excludes that leave out the carrier of the compilation, over another annotation manifest, writing the sources of
     * the annotation processor somewhere this plugin does not own, or, inside Maven, writing them in another charset
     * than it reads them back in. Nothing has been written when this fails.
     *
     * @param execution the compiler execution this generation belongs to
     * @param request the request the generator is about to run over
     * @throws MojoExecutionException naming both sides of the disagreement and the configuration that fixes it
     */
    protected final void verifyCompiler(CompilerExecution execution, Request request)
            throws MojoExecutionException {
        CompilerConfiguration compiler = compiler(execution);
        compiler.requireOneCompilingExecution(request);
        compiler.requireCompilerBetweenPreparationAndCompletion(project, lifecycles);
        CompilerConfiguration.Javac javac = compiler.requireAgreementWith(javaExecutable(), toolchainManager,
            session);
        compiler.requireAnnotationProcessor(project, javac);
        compiler.requireCompiledClasses();
        compiler.requireSourceFileAttribute();
        compiler.requireClassesOutput(request, javac);
        compiler.requireGeneratedSourcesCompiled(request);
        compiler.requireWholeModuleCompilation();
        compiler.requireCarrierSelected(request);
        compiler.requireManifestArgument(request, javac);
        compiler.requireProcessorSourcesOutput(request, javac);
        compiler.requireOneSourceEncoding(javac);
    }

    /**
     * Retires everything the previous cycle of this compilation owned and leaves the compiler no choice but to
     * run again.
     *
     * <p>The newest output of the previous compilation is read before the retirement, because the retirement may
     * remove it; the carrier the generation of this cycle emitted is dated past it afterwards, for the reason
     * {@code CarrierTimestamp} gives. A goal whose compilation the build switched off never calls this: see
     * {@code skips}.</p>
     *
     * @param request the request of this compilation, as the calling goal builds it from the project model; it is
     *     written again before the generator reads it
     * @throws MojoExecutionException if {@link #run running} the generator fails, or the carrier of this
     *     generation cannot be found or dated
     */
    protected final void prepare(Request request) throws MojoExecutionException {
        Path sourcesOutput = request.sourcesOutput();
        try {
            FileTime newest = CarrierTimestamp.newestOutput(request.classesOutput());
            run(GeneratorContract.Operation.PREPARE_COMPILE, request);
            if (CarrierTimestamp.refresh(sourcesOutput, newest).isEmpty()) {
                throw new MojoExecutionException("there is no compilation carrier of " + request.compilationId()
                    + " under " + sourcesOutput + ", although every generation emits one there: javac would compile"
                    + " this compilation without it, and the completion, which needs the class of the carrier, would"
                    + " fail. Run the generation of this compilation again.");
            }
        } catch (IOException failure) {
            throw new MojoExecutionException("cannot date the compilation carrier of "
                + request.compilationId() + " under " + sourcesOutput + " past the outputs of the previous"
                + " compilation", failure);
        }
    }

    /**
     * Publishes what javac accepted and seals the inventory of this compilation.
     *
     * <p>Maven runs this after the compiler goal bound to the same phase and stops the build at the first
     * failure, so a compilation javac rejected never reaches this step: the generation refuses
     * {@code failOnError=false} and {@code proc=only}, the settings that would let a compilation without
     * classes through. A compilation javac never ran at all — one whose sources the compiler found up to date —
     * leaves no provisional index behind, and completing without one would be completing a compilation that
     * did not happen: when no pending inventory is left either, the step says so and does nothing. A pending
     * inventory without a provisional index means the previous outputs were retired and the annotation processor
     * published nothing in their place: the step fails.</p>
     *
     * @param request the request of this compilation, as the calling goal builds it from the project model; it is
     *     written again before the generator reads it
     * @throws MojoExecutionException if {@link #run running} the generator fails, or if a pending inventory is
     *     left without a provisional index
     */
    protected final void complete(Request request) throws MojoExecutionException {
        Path pendingIndex = request.pendingIndexFile();
        if (Files.isRegularFile(pendingIndex)) {
            run(GeneratorContract.Operation.COMPLETE_COMPILE, request);
            return;
        }
        Path pendingInventory = request.pendingInventoryFile();
        if (Files.isRegularFile(pendingInventory)) {
            throw new MojoExecutionException("this build prepared the compilation of "
                + request.compilationId() + " — " + pendingInventory + " is there, so its previous outputs"
                + " have been retired — but javac left no " + pendingIndex
                + ". The StateGraph annotation processor did not run: it is what publishes the index of an"
                + " accepted compilation. Check that " + GeneratorContract.PROCESSOR
                + " is on the <annotationProcessorPaths> of this compilation and that annotation processing"
                + " is not switched off.");
        }
        getLog().info("StateGraph completes nothing for " + request.compilationId() + ": there is no "
            + pendingIndex + " and no " + pendingInventory
            + ", so javac did not compile this source set in this build");
    }

    /**
     * Writes {@code request} into its own work directory and runs {@code operation} of the generator over it.
     *
     * @param operation the generation, the preparation or the completion of the compilation
     * @param request the request of the compilation this goal belongs to
     * @throws MojoExecutionException if the request cannot be written, if no {@code java} the generator can run on
     *     is found, or if the generator cannot be started, is interrupted or leaves a nonzero status
     */
    protected final void run(GeneratorContract.Operation operation, Request request) throws MojoExecutionException {
        Path requestFile = request.workDirectory().resolve(REQUEST);
        write(requestFile, RequestDocument.renderGeneration(request));
        launch(operation, requestFile);
    }

    /**
     * Writes the Graphviz DOT of every machine the compilation of {@code execution} published into
     * {@code target/graphmaquina/<sourceSet>/dot}, through the generator's {@code export-dot} operation over the
     * runtime classpath of that compilation, the test classpath for {@code test}. A compilation that publishes no
     * index, as a module of the build that binds none of this plugin's goals leaves it, is skipped, and the goal says
     * so at info level.
     *
     * @param execution the compilation whose machines are drawn
     * @throws MojoExecutionException if the classpath is not resolved, the request cannot be written, or the generator
     *     cannot be started or leaves a nonzero status
     */
    protected final void export(CompilerExecution execution) throws MojoExecutionException {
        boolean main = execution == CompilerExecution.MAIN;
        Path classes = absolute(Path.of(main ? project.getBuild().getOutputDirectory()
            : project.getBuild().getTestOutputDirectory()));
        Path index = classes.resolve(GeneratorContract.PUBLISHED_INDEX);
        if (!Files.isRegularFile(index)) {
            getLog().info("StateGraph skips " + compilationId(execution) + ": the compilation publishes"
                + " no StateGraph index at " + index + ", so it declares no machine to export");
            return;
        }
        Path work = workDirectory(execution);
        List<Path> classpath = new ArrayList<>();
        for (Path element : main ? runtimeClasspathElements() : testClasspathElements()) {
            classpath.add(absolute(element));
        }
        Path requestFile = work.resolve(EXPORT_REQUEST);
        write(requestFile, RequestDocument.renderExport(classes, classpath, work.resolve(DIAGRAMS)));
        launch(GeneratorContract.Operation.EXPORT_DOT, requestFile);
    }

    /**
     * Prints the export index of every entry of the main compilation's compile classpath, without its own class
     * output, that publishes one, through the generator's {@code list-exports} operation: its location, the tool
     * version that wrote it, its machines and its symbols, and each reason {@code SG602} would refuse it.
     *
     * @throws MojoExecutionException if the compile classpath is not resolved, the request cannot be written, or the
     *     generator cannot be started or leaves a nonzero status
     */
    protected final void listExports() throws MojoExecutionException {
        Path classes = absolute(Path.of(project.getBuild().getOutputDirectory()));
        Path requestFile = workDirectory(CompilerExecution.MAIN).resolve(LIST_REQUEST);
        write(requestFile, RequestDocument.renderList(applicationClasspath(compileClasspathElements(), classes)));
        launch(GeneratorContract.Operation.LIST_EXPORTS, requestFile);
    }

    /** Writes {@code document} into {@code requestFile}, creating its directory. */
    private static void write(Path requestFile, String document) throws MojoExecutionException {
        try {
            Files.createDirectories(requestFile.getParent());
            Files.writeString(requestFile, document, StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new MojoExecutionException("cannot write the StateGraph request " + requestFile, failure);
        }
    }

    /** Runs {@code operation} of the generator over {@code requestFile}. */
    private void launch(GeneratorContract.Operation operation, Path requestFile) throws MojoExecutionException {
        List<String> command = new ArrayList<>();
        command.add(javaExecutable().value());
        command.add("-cp");
        command.add(generatorClasspath());
        command.add(GeneratorContract.MAIN_CLASS.value());
        command.add(operation.toString());
        command.add(GeneratorContract.REQUEST_ARGUMENT);
        command.add(requestFile.toString());
        getLog().debug("running the StateGraph generator: " + String.join(" ", command));
        execute(operation, requestFile, new ProcessBuilder(command));
    }

    /** Starts the generator, forwards what it printed and turns a nonzero status into a build failure. */
    private void execute(GeneratorContract.Operation operation, Path requestFile, ProcessBuilder command)
            throws MojoExecutionException {
        try {
            Process process = command
                    .directory(project.getBasedir())
                    .redirectOutput(ProcessBuilder.Redirect.INHERIT)
                    .start();
            String diagnostics;
            try (InputStream errors = process.getErrorStream()) {
                diagnostics = new String(errors.readAllBytes(), StandardCharsets.UTF_8).strip();
            }
            int status = process.waitFor();
            if (status != 0) {
                throw new MojoExecutionException("the StateGraph generator failed with status " + status
                    + " running '" + operation + "' for " + requestFile
                    + (diagnostics.isEmpty() ? "" : System.lineSeparator() + diagnostics));
            }
            if (!diagnostics.isEmpty()) {
                // The operation completed, so this is not a failure; it is still the only place the generator
                // has to report something a build should look at, and a silent error stream loses it.
                getLog().warn("the StateGraph generator reported while running '" + operation + "': "
                    + diagnostics);
            }
        } catch (IOException failure) {
            throw new MojoExecutionException("cannot run the StateGraph generator: "
                + String.join(" ", command.command()), failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new MojoExecutionException("interrupted while running the StateGraph generator '"
                + operation + "' for " + requestFile, interrupted);
        }
    }

    /**
     * The {@code java} executable the generator runs under: the configured one, else the one the selected
     * {@code jdk} toolchain provides, else the one of the JVM running Maven — whichever it is, once it is known
     * to belong to a JDK the generator can run on.
     */
    private Executable javaExecutable() throws MojoExecutionException {
        if (javaExecutable != null && !javaExecutable.isBlank()) {
            return requireJdk(new Executable(javaExecutable), "the configured <javaExecutable>");
        }
        Toolchain toolchain = toolchainManager.getToolchainFromBuildContext(ToolchainType.JDK.value(), session);
        if (toolchain != null) {
            Optional<Executable> tool = JdkTool.JAVA.in(toolchain);
            if (tool.isEmpty()) {
                throw new MojoExecutionException("the jdk toolchain selected for this build, " + toolchain
                    + ", provides no 'java' tool, so the StateGraph generator cannot be started."
                    + " Select a jdk toolchain that provides one, or configure <javaExecutable>.");
            }
            return requireJdk(tool.get(), "the java of the jdk toolchain selected for this build");
        }
        return requireJdk(new Executable(JdkTool.JAVA.in(Jdk.running()).toString()),
            "the java of the JVM running Maven");
    }

    /**
     * Refuses a {@code java} the generator cannot run on: one that names no file, on Windows neither as written nor
     * with the {@code .exe} that the process start adds to a file name without an extension; one with no {@code javac}
     * beside it, which belongs to a runtime without the jdk.compiler module the generator parses sources with;
     * and one whose JDK declares a release below 21 in its {@code release} file. A JDK without a readable
     * release file is not refused on its release. The JVM running Maven always passes that last check: the
     * descriptor of this plugin requires Java 21, so Maven refuses an older JVM before it loads a goal.
     *
     * @param java the executable, as the build configured or selected it
     * @param originDescription where the build took it from, as a failure names it
     * @return {@code java} itself
     * @throws MojoExecutionException naming the executable and what it lacks
     */
    private Executable requireJdk(Executable java, String originDescription) throws MojoExecutionException {
        String advice = " Point <javaExecutable>, or the jdk toolchain of the build, at the java of a JDK "
            + Jdk.MINIMUM_RELEASE + " or later.";
        if (!Files.isRegularFile(Jdk.launcher(java, project.getBasedir().toPath()))) {
            throw new MojoExecutionException("the StateGraph generator cannot be started, since " + originDescription
                + ", " + java + ", does not exist or is not a file." + advice);
        }
        Path home = Jdk.home(java, project.getBasedir().toPath());
        Path compiler = JdkTool.JAVAC.in(home);
        if (!Files.isRegularFile(compiler)) {
            throw new MojoExecutionException("the StateGraph generator needs the jdk.compiler module, but "
                + originDescription + ", " + java + ", has no " + compiler.getFileName() + " beside it, so it"
                + " belongs to a runtime, not a JDK." + advice);
        }
        int release = Jdk.release(home);
        if (release > 0 && release < Jdk.MINIMUM_RELEASE) {
            throw new MojoExecutionException("the StateGraph generator needs Java " + Jdk.MINIMUM_RELEASE
                + " or later, but " + originDescription + ", " + java + ", belongs to Java " + release + "." + advice);
        }
        return java;
    }

    /**
     * The classpath the generator runs over: the artifacts Maven resolved for this plugin from its own POM —
     * the generator, what the generator pulls in, and this plugin's own jar, which is inert there. The
     * dependencies of the project being built are never on it: they are what the generator reads, not what it
     * runs with.
     */
    private String generatorClasspath() {
        List<String> entries = new ArrayList<>();
        for (Artifact artifact : pluginArtifacts) {
            File file = artifact.getFile();
            if (file != null) {
                entries.add(file.getAbsolutePath());
            }
        }
        return String.join(File.pathSeparator, entries);
    }

    /** The identity of this compilation: the configured one, else {@code groupId:artifactId:sourceSet}. */
    private CompilationId compilationId(CompilerExecution execution) {
        if (compilationId != null && !compilationId.isBlank()) {
            return new CompilationId(compilationId);
        }
        return new CompilationId(project.getGroupId() + ':' + project.getArtifactId() + ':' + execution);
    }

    /** The build directory of the project, as an absolute path. */
    private Path buildDirectory() {
        return absolute(Path.of(project.getBuild().getDirectory()));
    }

    /** The directory that holds the requests, the manifests and the inventories of {@code execution}. */
    private Path workDirectory(CompilerExecution execution) {
        return buildDirectory().resolve(WORK).resolve(execution.toString());
    }

    /** The directory the generator writes the vocabulary of {@code execution} into, as an absolute path. */
    private Path generatedSources(CompilerExecution execution) {
        return buildDirectory().resolve(execution == CompilerExecution.MAIN ? "generated-sources"
            : "generated-test-sources").resolve(WORK);
    }

    /**
     * The configuration of the execution of the compiler that compiles {@code execution}, as
     * {@link CompilerConfiguration#of} picks it. Every goal asks {@link #skips} first, which skips a compilation the
     * default lifecycle runs no execution for, so there is one.
     */
    private CompilerConfiguration compiler(CompilerExecution execution) {
        return CompilerConfiguration.of(project, session, execution, lifecycles, generatedSources(execution))
            .orElseThrow(() -> new IllegalStateException("maven-compiler-plugin runs no execution of its "
                + execution.goal() + " goal in the default lifecycle of this project, which the goal should have"
                + " skipped"));
    }

    /**
     * The sources the generator parses: every source root javac compiles — the {@code <compileSourceRoots>} of the
     * compiler execution when it declares them, which replace the source roots of the project, else those — except
     * the two directories this build generates into, which its own outputs must never overlap, whatever symbolic links
     * their names lead through. A root the execution does not narrow is handed to the generator whole, and the
     * generator walks it with Ant's default excludes, not with plexus-utils' longer list; {@code SourcePatterns}
     * describes what that leaves in. That walk leaves out, as Gradle does, every directory whose name one of those
     * excludes names, with everything inside it, where the scanner of the compiler enters it, and fails on a directory
     * it cannot list, which that scanner reads as an empty one, so a root under which javac compiles a source inside
     * such a directory, or the walk would fail, is handed over as the files the compiler selects instead. A root the
     * includes or excludes of the compiler narrow is handed over as the very files they select, with the compiler's
     * own default excludes left out. Either is handed over under the name
     * {@link #spelling} gives it, which anchors the origins the generator publishes to the project directory.
     */
    private List<Path> originalSources(CompilerExecution execution, List<Path> roots, Path sourcesOutput,
            Path processorSourcesOutput) throws MojoExecutionException {
        CompilerConfiguration compiler = compiler(execution);
        SourcePatterns patterns = compiler.sourcePatterns();
        Set<Path> generated = Set.of(CompilerConfiguration.canonical(sourcesOutput),
            CompilerConfiguration.canonical(processorSourcesOutput));
        Path projectDirectory = Path.of(project.getBasedir().getAbsolutePath()).normalize();
        Path canonicalProject = CompilerConfiguration.canonical(projectDirectory);
        List<Path> sources = new ArrayList<>();
        for (Path root : roots) {
            Path declared = project.getBasedir().toPath().resolve(root);
            Path canonicalRoot = CompilerConfiguration.canonical(declared);
            if (generated.contains(canonicalRoot)) {
                continue;
            }
            Path source = spelling(declared, canonicalRoot, projectDirectory, canonicalProject);
            try {
                if (!patterns.narrow() && !GeneratorWalk.differs(source, patterns)) {
                    sources.add(source);
                    continue;
                }
                sources.addAll(patterns.select(source));
            } catch (IOException failure) {
                throw new MojoExecutionException("cannot read the sources under " + source + " that the "
                    + compiler.id() + " execution compiles", failure);
            }
        }
        return distinct(sources);
    }

    /**
     * The name the generator is handed for a source root. That is the root as the build spells it, normalized, unless
     * a {@code ..} after a symbolic link makes that name another directory, in which case it is the root as the file
     * system resolves it. A name that lies in the project directory as the request spells it is kept. Any other name
     * is replaced by the project directory as the request spells it followed by the path from the project directory
     * to the root once symbolic links are resolved, {@code ..} included, when three things hold: that path differs
     * from the one the name gives, the file system resolves the new name to the root itself, and the new name,
     * normalized lexically as the generator normalizes it, still gives that path. The last fails where the generator
     * would read the new name as another directory, as when the project directory is spelled through a link whose
     * path has fewer names than that path has {@code ..}: normalization drops the {@code ..} that would climb above
     * the root of the file system.
     *
     * <p>The generator publishes the origin of every source relative to the project directory as the request spells
     * it, lexically, and the absolute path of a source on another drive. So the origin of a source under a root named
     * outside the project directory, on the same drive, starts with the path from the project directory to the root
     * once symbolic links are resolved, unless the new name fails one of the last two conditions, in which case it
     * starts with the path from the project directory to the name the root keeps, which, read lexically, still leads
     * from the project directory to the root. The origin of a source under a root named in the project directory
     * starts with that name, which a symbolic link in the project directory can make differ from the resolved
     * path.</p>
     *
     * @param root the root as the build spells it, absolute
     * @param canonicalRoot the root as {@code CompilerConfiguration.canonical} resolves it
     * @param projectDirectory the project directory as the request spells it, normalized
     * @param canonicalProject the project directory as {@code CompilerConfiguration.canonical} resolves it
     * @return the name to hand the generator for that root
     */
    private static Path spelling(Path root, Path canonicalRoot, Path projectDirectory, Path canonicalProject) {
        Path spelled = root.normalize();
        if (!CompilerConfiguration.canonical(spelled).equals(canonicalRoot)) {
            spelled = canonicalRoot;
        }
        if (spelled.startsWith(projectDirectory)) {
            return spelled;
        }
        try {
            Path resolved = canonicalProject.relativize(canonicalRoot);
            if (projectDirectory.relativize(spelled).equals(resolved)) {
                return spelled;
            }
            // Not normalized: the generator relativizes the name lexically, while a file system that resolves the link
            // a project directory may be spelled through before the .. that leaves it reads the root through it. Where
            // the file system resolves .. first instead, the name reaches another directory and is not used.
            Path anchored = projectDirectory.resolve(resolved);
            boolean readAsResolved = projectDirectory.relativize(anchored.normalize()).equals(resolved);
            return readAsResolved && CompilerConfiguration.canonical(anchored).equals(canonicalRoot)
                ? anchored
                : spelled;
        } catch (IllegalArgumentException otherRoot) {
            // A root on another drive cannot be named from the project directory.
            return spelled;
        }
    }

    /** The classpath the generator resolves headers and published indexes against, without {@code own}. */
    private List<Path> applicationClasspath(List<Path> elements, Path own) {
        return distinct(elements.stream().map(this::absolute).filter((Path entry) -> !entry.equals(own)).toList());
    }

    /**
     * {@code paths} in their order, without those spelled as an earlier one is. They are compared by their spelling: on
     * Windows, two {@code Path}s that differ only in capitals are equal, and the request names both.
     */
    private static List<Path> distinct(List<Path> paths) {
        Map<String, Path> spelled = new LinkedHashMap<>();
        for (Path path : paths) {
            spelled.putIfAbsent(path.toString(), path);
        }
        return List.copyOf(spelled.values());
    }

    /** The files and directories the project model names. */
    private static List<Path> paths(List<String> spellings) {
        return spellings.stream().map(Path::of).toList();
    }

    private List<Path> runtimeClasspathElements() throws MojoExecutionException {
        try {
            return paths(project.getRuntimeClasspathElements());
        } catch (DependencyResolutionRequiredException failure) {
            throw new MojoExecutionException("the runtime classpath of " + project.getArtifactId()
                + " is not resolved, so the StateGraph export cannot load its machines", failure);
        }
    }

    private List<Path> compileClasspathElements() throws MojoExecutionException {
        try {
            return paths(project.getCompileClasspathElements());
        } catch (DependencyResolutionRequiredException failure) {
            throw new MojoExecutionException("the compile classpath of " + project.getArtifactId()
                + " is not resolved, so the StateGraph generator cannot read the declarations it depends on",
                failure);
        }
    }

    private List<Path> testClasspathElements() throws MojoExecutionException {
        try {
            return paths(project.getTestClasspathElements());
        } catch (DependencyResolutionRequiredException failure) {
            throw new MojoExecutionException("the test classpath of " + project.getArtifactId()
                + " is not resolved, so the StateGraph generator cannot read the declarations it depends on",
                failure);
        }
    }

    /** {@code path} against the project directory when the project model left it relative. */
    private Path absolute(Path path) {
        return project.getBasedir().toPath().resolve(path).normalize();
    }

    /**
     * The values of one generation request, as the generator's flat JSON object carries them. Every path is an
     * absolute execution path, written exactly as the project model resolved it.
     *
     * @param projectDirectory the directory the compilation belongs to, whose absolute path the request carries as
     *     Maven's own {@code File} spells it
     * @param sources the original source roots, or the files of them the compiler selects, which never overlap
     *     an output directory
     * @param classpath the compile classpath the generator resolves headers and published indexes against
     * @param sourcesOutput where the generated vocabulary is written
     * @param processorSourcesOutput where the annotation processor writes its own sources
     * @param classesOutput where javac writes the classes of this compilation
     * @param workDirectory where the manifests and the inventories of this compilation live
     * @param compilationId the identity of the project and source set: the configured one, else
     *     {@code groupId:artifactId:sourceSet}
     * @param release the Java release javac compiles the source set at, empty when the compiler names
     *     none this plugin understands, which the generator reads as release 21
     * @param encoding the name of the charset javac reads the sources in, empty when the build names
     *     none, which the generator reads as UTF-8
     */
    record Request(@NonNull File projectDirectory, @NonNull List<Path> sources, @NonNull List<Path> classpath,
            @NonNull Path sourcesOutput, @NonNull Path processorSourcesOutput, @NonNull Path classesOutput,
            @NonNull Path workDirectory, @NonNull CompilationId compilationId, @NonNull Optional<Integer> release,
            @NonNull Optional<EncodingName> encoding) {

        /** Copies the two lists, so a request never reflects a later change of the collection it was built from. */
        Request {
            sources = List.copyOf(sources);
            classpath = List.copyOf(classpath);
        }

        /**
         * The manifest of this compilation, which the generator writes and the annotation processor reads.
         *
         * @return the absolute path of the annotation manifest
         */
        public Path manifestFile() {
            return workDirectory.toAbsolutePath().normalize().resolve(GeneratorContract.MANIFEST);
        }

        /**
         * The provisional index of this compilation, which the annotation processor writes during javac and the
         * completion, or else the next preparation, removes.
         *
         * @return the absolute path of the provisional index
         */
        public Path pendingIndexFile() {
            return classesOutput.toAbsolutePath().normalize().resolve(GeneratorContract.PENDING_INDEX);
        }

        /**
         * The inventory of what this cycle retired, which the preparation writes before it retires anything and
         * the completion removes; a cycle that never completes leaves it to the next preparation.
         *
         * @return the absolute path of the pending inventory
         */
        public Path pendingInventoryFile() {
            return workDirectory.toAbsolutePath().normalize().resolve(GeneratorContract.PENDING_INVENTORY);
        }
    }

    /**
     * The packaging of a project, which a build extension may add to.
     *
     * @param value the packaging, as the POM spells it
     */
    private record Packaging(@NonNull String value) {

        /** The packaging of a parent and of an aggregator, which binds no compiler. */
        private static final Packaging POM = new Packaging("pom");

        @Override
        public String toString() {
            return value;
        }
    }
}
