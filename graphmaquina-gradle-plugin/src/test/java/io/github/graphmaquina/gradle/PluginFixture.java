package io.github.graphmaquina.gradle;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static io.github.graphmaquina.gradle.CrossModuleProject.CONSUMER;
import static io.github.graphmaquina.gradle.CrossModuleProject.DESK;
import static io.github.graphmaquina.gradle.CrossModuleProject.LOANS;
import static io.github.graphmaquina.gradle.CrossModuleProject.PRODUCER;
import static io.github.graphmaquina.gradle.CrossModuleProject.REFUSALS;
import static io.github.graphmaquina.gradle.OrderNames.ACTIONS;
import static io.github.graphmaquina.gradle.OrderNames.ORDERS;
import static io.github.graphmaquina.gradle.OrderNames.UNRELATED;

/**
 * Test-only helper that materializes minimal Gradle projects applying the StateGraph plugin and runs them through
 * TestKit. This is test-support code, not a production API.
 *
 * <p>The project directory of every fixture but {@link #applicationOnly} is {@value #FIXTURE_PROJECT}: it carries a
 * space and a non-ASCII character in its name, so the functional tests that run a generation also exercise the request
 * encoding and the process invocation over a path that is not plain ASCII.</p>
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class PluginFixture {

    /** The directory every fixture but {@link #applicationOnly} writes its build into, under the given directory. */
    private static final String FIXTURE_PROJECT = "fixture project ñ";

    /** The version every StateGraph artifact of the fixture repository is published under. */
    private static final PluginVersion VERSION = new PluginVersion(requireProperty("graphmaquina.version"));

    /** The Lombok version the entity's accessors are generated with; declared before the StateGraph processor. */
    private static final String LOMBOK = requireProperty("graphmaquina.lombokVersion");

    /** The JUnit platform the fixture with plain tests runs its own test source set on. */
    private static final String JUNIT = requireProperty("graphmaquina.junitVersion");

    /** Marker the fixture's classpath reporting task prefixes every runtime entry with. */
    private static final String RUNTIME_ENTRY = "RUNTIME_CLASSPATH_ENTRY=";

    /** Marker the fixture's source-root reporting task prefixes every source directory with. */
    private static final String SOURCE_ROOT = "MAIN_SOURCE_ROOT=";

    /** Marker the fixture's compiler-argument reporting task prefixes every argument with. */
    private static final String TEST_COMPILER_ARG = "TEST_COMPILER_ARG=";

    /** The published index a compilation leaves beside its classes. */
    static final ArchiveEntry EXPORTS = new ArchiveEntry("META-INF/graphmaquina/exports.json");

    /** The manifest and index schema this release of the tool reads. */
    private static final int SCHEMA_VERSION = 2;

    /** The file Maven repository the parent build published core, codegen and the processor to. */
    static final Path FIXTURE_REPOSITORY = Path.of(System.getProperty("graphmaquina.fixtureRepository"));

    /** The published index of the main compilation, beside its classes. */
    static final Path MAIN_EXPORTS = Path.of("build/classes/java/main/META-INF/graphmaquina/exports.json");

    /** The inventory the preparation of the main compilation writes before it retires anything. */
    static final Path MAIN_PENDING_INVENTORY = Path.of("build/graphmaquina/main/owned-outputs.pending.json");

    /** What a test says when {@link #MAIN_PENDING_INVENTORY} is there after a refusal that precedes the preparation. */
    static final String PREPARATION_NEVER_RAN = "the preparation never ran";

    /** The build script of a project, relative to its directory. */
    static final Path BUILD_SCRIPT = Path.of("build.gradle.kts");

    /** The settings script of a build, relative to the directory of its root project. */
    static final Path SETTINGS_SCRIPT = Path.of("settings.gradle.kts");

    /** The directory of the original main sources of a project, relative to its directory. */
    static final Path MAIN_SOURCES = Path.of("src/main/java");

    /** The file, in the work directory of a source set, of the request its generation task writes. */
    static final Path REQUEST_FILE = Path.of("request.json");

    /** The file, in the work directory of a source set, of the inventory the completion of its compilation seals. */
    private static final Path INVENTORY_FILE = Path.of("owned-outputs.json");

    /** An encoding other than the one the generator reads by default. */
    static final EncodingName LATIN_1 = new EncodingName("ISO-8859-1");

    /** Where a project keeps the jar of another build: every fixture depends on the jars of {@code lib}. */
    static final Path PRODUCER_JAR = Path.of("lib/producer.jar");

    /** The line of the build script that names the group of the project. */
    static final String GROUP = "group = \"fx.build\"";

    /** The system property that names the directory of the sources of the cross-module builds. */
    private static final String CROSS_MODULE = "graphmaquina.crossModule";

    /** The declaration that makes the test source set take part, a line of the {@code dependencies} block. */
    private static final String TEST_PROCESSOR =
            "    testAnnotationProcessor(\"io.github.graphmaquina:graphmaquina-processor:" + VERSION + "\")\n";

    /** The task that runs {@code app.Scenario}, the program of the cross-module builds. */
    private static final String RUN_SCENARIO = """
            tasks.register<JavaExec>("runScenario") {
                classpath = sourceSets.getByName("main").runtimeClasspath
                mainClass = "app.Scenario"
            }
            """;

    /**
     * The program {@code fxs.Bookkeeping}: it books a stay, captures its deposit and its balance, captures the
     * deposit of a booking that was never booked, and prints what each call did.
     */
    private static final String BOOKKEEPING = """
            package fxs;

            import io.github.graphmaquina.api.Outcome;
            import io.github.graphmaquina.api.SubmachineStart;
            import io.github.graphmaquina.api.TransitionRecord;

            /** Runs a stay through both of its payments, then a payment whose booking was never booked. */
            public final class Bookkeeping {

                private Bookkeeping() {
                }

                public static void main(String[] arguments) {
                    Ledger ledger = new Ledger();
                    Payment deposit = new Payment("deposit");
                    Payment balance = new Payment("balance");
                    Booking stay = new Booking("stay", deposit, balance);
                    Payment early = new Payment("early");
                    Booking unbooked = new Booking("unbooked", early, new Payment("late"));
                    ledger.register(stay);
                    ledger.register(unbooked);
                    try (Billing billing = BillingRuntime.builder(ledger).build()) {
                        print("book", billing.bookings().book(stay));
                        print("deposit", billing.payments().capture(deposit));
                        print("balance", billing.payments().capture(balance));
                        print("early", billing.payments().capture(early));
                    }
                    System.out.println("BILLING states stay=" + stay.status() + " deposit=" + deposit.status()
                            + " balance=" + balance.status() + " unbooked=" + unbooked.status()
                            + " early=" + early.status());
                }

                /** Prints the status of {@code outcome}, then its refusal, its hops and its starts. */
                private static void print(String call, Outcome<?, ?, ?> outcome) {
                    StringBuilder line = new StringBuilder("BILLING ").append(call).append(' ')
                            .append(outcome.status());
                    if (outcome instanceof Outcome.Rejected<?, ?, ?> rejected) {
                        line.append(' ').append(rejected.kind()).append(' ').append(rejected.reason().text());
                    }
                    for (TransitionRecord<?, ?, ?> hop : outcome.records()) {
                        line.append(' ').append(hop.from()).append('-').append(hop.transition())
                                .append("->").append(hop.to());
                    }
                    for (SubmachineStart<?, ?, ?> start : outcome.starts()) {
                        line.append(" start ").append(start.node()).append(':').append(start.child())
                                .append(':').append(start.initial());
                    }
                    System.out.println(line);
                }
            }
            """;

    private final Path directory;

    private final PluginOrigin pluginOrigin;

    /**
     * Writes a settings file and a build script that applies only the {@code java} and {@code io.github.graphmaquina}
     * plugins, with no further configuration.
     *
     * @param directory the project directory to materialize the build into
     * @return a fixture bound to the written project
     * @throws IOException if the build files cannot be written
     */
    public static PluginFixture applicationOnly(Path directory) throws IOException {
        Files.writeString(directory.resolve(SETTINGS_SCRIPT), """
                rootProject.name = "graphmaquina-plugin-fixture"
                """);
        Files.writeString(directory.resolve(BUILD_SCRIPT), """
                plugins {
                    java
                    id("io.github.graphmaquina")
                }
                """);
        return new PluginFixture(directory, PluginOrigin.INJECTED);
    }

    /**
     * Writes the shared adapter domain — {@code fx.Status}, {@code fx.Transition}, {@code fx.Order},
     * {@code fx.Actions}, {@code fx.OrderRefusal}, {@code fx.Orders} and the unmarked {@code fx.Unrelated} — into a
     * build that resolves StateGraph from {@code repository}, compiles with Lombok before the StateGraph processor,
     * declares that processor for both the main and the test source set and uses the project's own strict compiler
     * options.
     *
     * @param directory the temporary directory to materialize the project under
     * @param repository the file Maven repository the StateGraph artifacts were published to
     * @return a fixture bound to the written project
     * @throws IOException if the project cannot be written
     * @throws IllegalStateException if {@code repository} is not an existing directory
     */
    public static PluginFixture basic(Path directory, Path repository) throws IOException {
        return materialize(directory, repository, PluginOrigin.INJECTED,
                Map.of(ScriptSlot.TEST_DEPENDENCIES, TEST_PROCESSOR));
    }

    /**
     * The same domain, in a build that declares the plugin with a version and resolves it — plugin marker and
     * plugin jar — from the fixture repository, with nothing injected by TestKit. It is the shape of a consumer
     * build outside this repository. Only its main source set declares the StateGraph processor.
     *
     * @param directory the temporary directory to materialize the project under
     * @param repository the file Maven repository the StateGraph artifacts and the plugin were published to
     * @return a fixture bound to the written project
     * @throws IOException if the project cannot be written
     */
    public static PluginFixture publishedPlugin(Path directory, Path repository) throws IOException {
        return materialize(directory, repository, PluginOrigin.PUBLISHED, Map.of());
    }

    /**
     * The two cross-module scenarios as one multi-project build of the subprojects {@code producer} and
     * {@code consumer}, each holding the sources of its side of {@link #crossModuleSources}. Both apply the
     * {@code java} plugin and the StateGraph plugin with its version, resolved from {@code repository} as
     * {@link #publishedPlugin} resolves it, and carry the dependencies and the compiler options of every fixture
     * build; {@code consumer} also depends on {@code project(":producer")} and registers {@code runScenario}, a
     * {@code JavaExec} task of {@code app.Scenario}.
     *
     * <p>The fixture is bound to the root project, which has only a settings file: no build script, no plugin, and
     * so no build output. The helpers that read or rewrite the build script, or read what a build leaves under
     * {@code build}, target files of the root this build never has, so they do not apply to it:
     * {@link #appendToBuildScript}, {@link #replaceInBuildScript},
     * {@link #addRunScenario}, {@link #replaceGeneratorWithOneThatReports}, {@link #writeSources},
     * {@link #jarContains}, {@link #localExports}, {@link #publishedOrigin}, {@link #request},
     * {@link #manifestDependencies}, {@link #inventoryIsSealed} and the like. Nor do the reporting helpers, though
     * they do not fail: {@link #mainSourceRoots} and {@link #runtimeClasspathContains} run their reporting task by
     * name from the root, which Gradle runs in both subprojects, so they answer for the two at once. A test reaches a
     * subproject through paths relative to the root, such as {@code consumer/build/...}, and runs its tasks by path,
     * such as {@code :consumer:runScenario}.</p>
     *
     * @param directory the temporary directory to materialize the build under
     * @param repository the file Maven repository the StateGraph artifacts and the plugin were published to
     * @return a fixture bound to the root project of the written build
     * @throws IOException if the build cannot be written
     * @throws IllegalStateException if {@code repository} is not an existing directory
     */
    public static PluginFixture multiProject(Path directory, Path repository) throws IOException {
        return multiProject(directory, repository, JavaAccessor.JAVA);
    }

    /**
     * The build {@link #multiProject(Path, Path)} writes, with a {@code producer} that applies {@code java-library}
     * in place of {@code java}, as a library module does. The same limits apply to the fixture it returns.
     *
     * @param directory the temporary directory to materialize the build under
     * @param repository the file Maven repository the StateGraph artifacts and the plugin were published to
     * @return a fixture bound to the root project of the written build
     * @throws IOException if the build cannot be written
     * @throws IllegalStateException if {@code repository} is not an existing directory
     */
    public static PluginFixture multiProjectWithLibraryProducer(Path directory, Path repository) throws IOException {
        return multiProject(directory, repository, JavaAccessor.JAVA_LIBRARY);
    }

    /**
     * A multi-project build of three subprojects, each holding the sources {@link #crossModuleSources} reads for it:
     * {@code refusals}, an enum of reasons and a detail, whose build script applies {@code java} alone and depends on
     * core alone; {@code loans}, the machine that names that enum; and {@code desk}, the program {@code runScenario}
     * runs. {@code refusals} applies {@code java} and not {@code java-library}, whose consumers compile against its
     * directory of classes, so that {@code loans} takes the enum from a jar. {@code loans} and {@code desk} carry the
     * build script of every fixture build. The limits of {@link #multiProject(Path, Path)} apply to the fixture it
     * returns.
     *
     * @param directory the temporary directory to materialize the build under
     * @param repository the file Maven repository the StateGraph artifacts and the plugin were published to
     * @return a fixture bound to the root project of the written build
     * @throws IOException if the build cannot be written
     * @throws IllegalStateException if {@code repository} is not an existing directory
     */
    public static PluginFixture reasonsOfAnotherModule(Path directory, Path repository) throws IOException {
        String participant = buildScript(JavaAccessor.JAVA, PluginOrigin.PUBLISHED, Map.of());
        Map<CrossModuleProject, String> scripts = new EnumMap<>(CrossModuleProject.class);
        scripts.put(REFUSALS, """
                plugins {
                    java
                }

                %1$s
                version = "1.0.0"

                java {
                    toolchain { languageVersion = JavaLanguageVersion.of(21) }
                }

                dependencies {
                    implementation("io.github.graphmaquina:graphmaquina-core:%2$s")
                }

                """.formatted(GROUP, VERSION) + compilerOptions());
        scripts.put(LOANS, participant + """
                dependencies {
                    implementation(project(":refusals"))
                }
                """);
        scripts.put(DESK, participant + """
                dependencies {
                    implementation(project(":refusals"))
                    implementation(project(":loans"))
                }

                """ + RUN_SCENARIO);
        return multiProject(directory, repository, scripts);
    }

    /** The multi-project build, with a {@code producer} that applies {@code producerPlugin}. */
    private static PluginFixture multiProject(Path directory, Path repository, JavaAccessor producerPlugin)
            throws IOException {
        Map<CrossModuleProject, String> scripts = new EnumMap<>(CrossModuleProject.class);
        scripts.put(PRODUCER, buildScript(producerPlugin, PluginOrigin.PUBLISHED, Map.of()));
        scripts.put(CONSUMER, buildScript(JavaAccessor.JAVA, PluginOrigin.PUBLISHED, Map.of()) + """
                dependencies {
                    implementation(project(":producer"))
                }

                """ + RUN_SCENARIO);
        return multiProject(directory, repository, scripts);
    }

    /** The multi-project build of the projects of {@code scripts}, each with its build script and its sources. */
    private static PluginFixture multiProject(Path directory, Path repository,
            Map<CrossModuleProject, String> scripts) throws IOException {
        requireRepository(repository);
        Path build = Files.createDirectories(directory.resolve(FIXTURE_PROJECT));
        String included = scripts.keySet().stream()
                .map((CrossModuleProject project) -> '"' + project.directory() + '"')
                .collect(Collectors.joining(", ", "include(", ")\n"));
        Files.writeString(build.resolve(SETTINGS_SCRIPT), settings(repository) + included);
        PluginFixture fixture = new PluginFixture(build, PluginOrigin.PUBLISHED);
        for (Map.Entry<CrossModuleProject, String> script : scripts.entrySet()) {
            CrossModuleProject project = script.getKey();
            fixture.writeFile(project.file(BUILD_SCRIPT), script.getValue());
            for (Map.Entry<TypeName, String> source : crossModuleSources(project).entrySet()) {
                write(build.resolve(project.file(MAIN_SOURCES)), source.getKey(), source.getValue(),
                        StandardCharsets.UTF_8);
            }
        }
        return fixture;
    }

    /**
     * The project {@link #basic} writes, with {@code sources} in place of the shared adapter domain.
     *
     * @param directory the temporary directory to materialize the project under
     * @param repository the file Maven repository the StateGraph artifacts were published to
     * @param sources the compilation units of the main source set, keyed by qualified name
     * @return a fixture bound to the written project
     * @throws IOException if the project cannot be written
     * @throws IllegalStateException if {@code repository} is not an existing directory
     */
    public static PluginFixture project(Path directory, Path repository, Map<TypeName, String> sources)
            throws IOException {
        PluginFixture fixture = basic(directory, repository);
        fixture.writeSources(sources);
        return fixture;
    }

    /**
     * The same project, with a test source set that declares no StateGraph processor at all: plain JUnit tests
     * beside a main source set that does declare one. It is the shape of every project whose tests only assert
     * on the machines the main sources declare.
     *
     * @param directory the temporary directory to materialize the project under
     * @param repository the file Maven repository the StateGraph artifacts were published to
     * @return a fixture bound to the written project
     * @throws IOException if the project cannot be written
     */
    public static PluginFixture plainJUnitTests(Path directory, Path repository) throws IOException {
        Map<ScriptSlot, String> plainTests = Map.of(ScriptSlot.TEST_DEPENDENCIES, """
                        testImplementation(platform("org.junit:junit-bom:%1$s"))
                        testImplementation("org.junit.jupiter:junit-jupiter")
                        testRuntimeOnly("org.junit.platform:junit-platform-launcher")
                """.formatted(JUNIT), ScriptSlot.LAST, """
                tasks.named<Test>("test") {
                    useJUnitPlatform()
                }

                tasks.register("printTestCompilerArgs") {
                    val arguments = tasks.named<JavaCompile>("compileTestJava").map { it.options.allCompilerArgs }
                    doLast {
                        arguments.get().forEach { println("%1$s" + it) }
                    }
                }
                """.formatted(TEST_COMPILER_ARG));
        PluginFixture fixture = materialize(directory, repository, PluginOrigin.INJECTED, plainTests);
        fixture.writeTestSource(new TypeName("fx.OrderTest"), """
                package fx;

                import static org.junit.jupiter.api.Assertions.assertEquals;

                import org.junit.jupiter.api.Test;

                /** A plain JUnit test: nothing it declares belongs to a graph. */
                class OrderTest {

                    @Test
                    void anOrderStartsNew() {
                        assertEquals(Status.NEW, new Order().getStatus());
                    }
                }
                """);
        return fixture;
    }

    /**
     * The same project as {@link #basic}, with a block that realizes both {@code JavaCompile} tasks — and so
     * runs every configuration action they carry — before the {@code dependencies} block declares the
     * processor either source set takes part with. It is the ordering a build script falls into as soon as it
     * configures a compilation near the top of the file.
     *
     * @param directory the temporary directory to materialize the project under
     * @param repository the file Maven repository the StateGraph artifacts were published to
     * @return a fixture bound to the written project
     * @throws IOException if the project cannot be written
     */
    public static PluginFixture realizingCompilationsEarly(Path directory, Path repository) throws IOException {
        return materialize(directory, repository, PluginOrigin.INJECTED, Map.of(
                ScriptSlot.TEST_DEPENDENCIES, TEST_PROCESSOR, ScriptSlot.BEFORE_DEPENDENCIES, """
                // Realized before anything is declared for them, which is what the wiring must survive.
                tasks.named<JavaCompile>("compileJava").get()
                tasks.named<JavaCompile>("compileTestJava").get()
                """));
    }

    /**
     * Appends {@code snippet} to the build script, which is what a build script that carried it from the start
     * declares last.
     *
     * @param snippet the Kotlin DSL to append
     * @throws IOException if the build script cannot be rewritten
     */
    public void appendToBuildScript(String snippet) throws IOException {
        Path script = directory.resolve(BUILD_SCRIPT);
        Files.writeString(script, Files.readString(script, StandardCharsets.UTF_8) + "\n" + snippet,
                StandardCharsets.UTF_8);
    }

    /**
     * Registers {@code runScenario}, a {@code JavaExec} task that runs {@code app.Scenario}, the program of the
     * cross-module builds, on the runtime classpath of the main source set, as the consumer of
     * {@link #multiProject} does.
     *
     * @throws IOException if the build script cannot be rewritten
     */
    public void addRunScenario() throws IOException {
        appendToBuildScript(RUN_SCENARIO);
    }

    /**
     * Replaces the one occurrence of {@code target} in the build script with {@code replacement}.
     *
     * @param target the text to replace, which the build script must carry exactly once
     * @param replacement the text to put in its place
     * @throws IOException if the build script cannot be rewritten
     * @throws IllegalStateException if the build script does not carry {@code target} exactly once
     */
    public void replaceInBuildScript(String target, String replacement) throws IOException {
        Path script = directory.resolve(BUILD_SCRIPT);
        String content = Files.readString(script, StandardCharsets.UTF_8);
        int index = content.indexOf(target);
        if (index < 0 || content.indexOf(target, index + 1) >= 0) {
            throw new IllegalStateException("the build script does not carry exactly one " + target);
        }
        Files.writeString(script, content.substring(0, index) + replacement
                + content.substring(index + target.length()), StandardCharsets.UTF_8);
    }

    /** Gives the project another group than every other fixture has, so that its compilations are not theirs. */
    void moveToTheGroupOfAConsumer() throws IOException {
        replaceInBuildScript(GROUP, "group = \"cx.build\"");
    }

    /**
     * Selects a toolchain of Java {@code version} in place of the one of Java 21 the build script declares.
     *
     * @param version the language version of the toolchain
     * @throws IOException if the build script cannot be rewritten
     */
    public void selectToolchain(int version) throws IOException {
        replaceInBuildScript("languageVersion = JavaLanguageVersion.of(21)",
                "languageVersion = JavaLanguageVersion.of(" + version + ")");
    }

    /**
     * Takes {@code options.release} out of the build script, so that no compilation names a release.
     *
     * @throws IOException if the build script cannot be rewritten
     */
    public void nameNoRelease() throws IOException {
        replaceInBuildScript("options.release = 21\n", "");
    }

    /**
     * Takes {@code options.encoding} out of the build script, so that no compilation names an encoding.
     *
     * @throws IOException if the build script cannot be rewritten
     */
    public void nameNoEncoding() throws IOException {
        replaceInBuildScript("options.encoding = \"UTF-8\"\n", "");
    }

    /**
     * Writes {@code content} to {@code relativePath} under the project directory in UTF-8, creating its directory.
     *
     * @param relativePath the path of the file, relative to the project directory
     * @param content the text of the file
     * @throws IOException if the file cannot be written
     */
    public void writeFile(Path relativePath, String content) throws IOException {
        writeFile(relativePath, content.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Writes {@code content} as it is to {@code relativePath} under the project directory, creating its directory,
     * so a test can leave a file that is not text at all.
     *
     * @param relativePath the path of the file, relative to the project directory
     * @param content the bytes of the file
     * @throws IOException if the file cannot be written
     */
    public void writeFile(Path relativePath, byte[] content) throws IOException {
        Path file = directory.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.write(file, content);
    }

    /**
     * Replaces the generator with a stand-in that only prints {@code line} on its error stream and exits with
     * status {@code 0}, so a test can watch what the build does with a generator that completes while it
     * reports something. The stand-in is compiled here and declared in the {@code graphmaquinaGenerator}
     * configuration, which keeps the real generator out of it.
     *
     * @param line the line the stand-in prints, without quotes or backslashes
     * @throws IOException if the stand-in cannot be written or packaged
     * @throws IllegalStateException if the stand-in does not compile
     */
    public void replaceGeneratorWithOneThatReports(String line) throws IOException {
        Path sources = Files.createDirectories(directory.resolve("stand-in-generator/src"));
        Path classes = Files.createDirectories(directory.resolve("stand-in-generator/classes"));
        Path main = sources.resolve("CodegenMain.java");
        Files.writeString(main, """
                package io.github.graphmaquina.codegen;

                /** A stand-in generator that reports on its error stream and completes. */
                public final class CodegenMain {

                    private CodegenMain() {
                    }

                    public static void main(String[] arguments) {
                        System.err.println("%s");
                    }
                }
                """.formatted(line), StandardCharsets.UTF_8);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int status = compiler.run(null, null, null, "--release", "21", "-d", classes.toString(), main.toString());
        if (status != 0) {
            throw new IllegalStateException("the stand-in generator does not compile: status " + status);
        }
        String entry = "io/github/graphmaquina/codegen/CodegenMain.class";
        try (ZipOutputStream out = new ZipOutputStream(
                Files.newOutputStream(directory.resolve("stand-in-codegen.jar")), StandardCharsets.UTF_8)) {
            out.putNextEntry(new ZipEntry(entry));
            out.write(Files.readAllBytes(classes.resolve(entry)));
            out.closeEntry();
        }
        appendToBuildScript("""
                dependencies {
                    "graphmaquinaGenerator"(files("stand-in-codegen.jar"))
                }
                """);
    }

    /** Writes the shared project, with {@code additions} spliced into its build script. */
    private static PluginFixture materialize(Path directory, Path repository, PluginOrigin pluginOrigin,
            Map<ScriptSlot, String> additions) throws IOException {
        requireRepository(repository);
        Path project = Files.createDirectories(directory.resolve(FIXTURE_PROJECT));
        Files.writeString(project.resolve(SETTINGS_SCRIPT), settings(repository));
        Files.writeString(project.resolve(BUILD_SCRIPT), buildScript(JavaAccessor.JAVA, pluginOrigin, additions));
        PluginFixture fixture = new PluginFixture(project, pluginOrigin);
        fixture.writeSources(domainSources());
        return fixture;
    }

    /** Refuses a {@code repository} that is not an existing directory, saying what stages it. */
    private static void requireRepository(Path repository) {
        if (!Files.isDirectory(repository)) {
            throw new IllegalStateException("the fixture repository " + repository + " does not exist; run"
                    + " ./gradlew :graphmaquina-core:publishMavenPublicationToAdapterTestsRepository"
                    + " :graphmaquina-codegen:publishMavenPublicationToAdapterTestsRepository"
                    + " :graphmaquina-processor:publishMavenPublicationToAdapterTestsRepository first");
        }
    }

    /**
     * The settings file: the plugin repositories and the dependency repositories both start with the fixture
     * repository, followed by Maven Central, and the plugin repositories end with the Gradle plugin portal.
     */
    private static String settings(Path repository) {
        String url = repository.toUri().toString();
        return """
                pluginManagement {
                    repositories {
                        maven { url = uri("%s") }
                        mavenCentral()
                        gradlePluginPortal()
                    }
                }

                dependencyResolutionManagement {
                    repositories {
                        maven { url = uri("%s") }
                        mavenCentral()
                    }
                }

                rootProject.name = "fixture"
                """.formatted(url, url);
    }

    /**
     * The build script: the Java plugin {@code javaPlugin} and the StateGraph plugin, a Java 21 toolchain, the
     * strict compiler options, Lombok before the StateGraph processor, and the three reporting tasks the
     * assertions read: {@code printRuntimeClasspath}, {@code printSourceRoots} and {@code printGeneratorLauncher},
     * with {@code additions} in their slots.
     */
    private static String buildScript(JavaAccessor javaPlugin, PluginOrigin pluginOrigin,
            Map<ScriptSlot, String> additions) {
        return projectDeclaration(javaPlugin, pluginOrigin, additions) + dependencies(additions)
                + compilerOptions() + reportingTasks(additions);
    }

    /**
     * The plugins, the group and version, the Java 21 toolchain, and what {@code additions} hold for the slot before
     * the {@code dependencies} block.
     */
    private static String projectDeclaration(JavaAccessor javaPlugin, PluginOrigin pluginOrigin,
            Map<ScriptSlot, String> additions) {
        return """
                import io.github.graphmaquina.gradle.GenerateGraphApi

                plugins {
                    %3$s
                    id("io.github.graphmaquina")%1$s
                }

                group = "fx.build"
                version = "1.0.0"

                java {
                    toolchain { languageVersion = JavaLanguageVersion.of(21) }
                }

                configurations.all {
                    resolutionStrategy.cacheChangingModulesFor(0, "seconds")
                }

                %2$s
                """.formatted(pluginOrigin.versionClause(), ScriptSlot.BEFORE_DEPENDENCIES.in(additions),
                javaPlugin.spelling());
    }

    /** The {@code dependencies} block: Lombok before the StateGraph processor, and the test dependencies. */
    private static String dependencies(Map<ScriptSlot, String> additions) {
        return """
                dependencies {
                    implementation("io.github.graphmaquina:graphmaquina-core:%1$s")
                    implementation(fileTree("lib") { include("*.jar") })
                    compileOnly("org.projectlombok:lombok:%2$s")
                    // Lombok first: the processor reads the accessors Lombok generates on Order.
                    annotationProcessor("org.projectlombok:lombok:%2$s")
                    annotationProcessor("io.github.graphmaquina:graphmaquina-processor:%1$s")
                %3$s}

                """.formatted(VERSION, LOMBOK, ScriptSlot.TEST_DEPENDENCIES.in(additions));
    }

    /** The strict compiler options every compilation of the fixture runs with. */
    private static String compilerOptions() {
        return """
                tasks.withType<JavaCompile>().configureEach {
                    options.encoding = "UTF-8"
                    options.release = 21
                    options.compilerArgs.addAll(listOf("-Xlint:all,-serial", "-Werror"))
                }

                """;
    }

    /** The three reporting tasks the assertions read, and what {@code additions} hold for the slot after them. */
    private static String reportingTasks(Map<ScriptSlot, String> additions) {
        return """
                tasks.register("printRuntimeClasspath") {
                    val entries = configurations.named("runtimeClasspath")
                    doLast {
                        entries.get().files.forEach { println("%1$s" + it.name) }
                    }
                }

                tasks.register("printSourceRoots") {
                    val roots = provider {
                        sourceSets.getByName("main").java.srcDirs.map { it.absolutePath }.sorted()
                    }
                    doLast {
                        roots.get().forEach { println("%2$s" + it) }
                    }
                }

                tasks.register("printGeneratorLauncher") {
                    val generator = tasks.named<GenerateGraphApi>("generateStateGraphApi")
                            .flatMap { it.javaLauncher }
                    val toolchain = javaToolchains.launcherFor(java.toolchain)
                    val compiler = tasks.named<JavaCompile>("compileJava").flatMap { it.javaCompiler }
                    doLast {
                        println("GENERATOR_LAUNCHER=" + generator.get().executablePath.asFile.absolutePath)
                        println("GENERATOR_LANGUAGE_VERSION="
                                + generator.get().metadata.languageVersion.asInt())
                        println("TOOLCHAIN_LAUNCHER=" + toolchain.get().executablePath.asFile.absolutePath)
                        println("COMPILER_HOME=" + compiler.get().metadata.installationPath.asFile.absolutePath)
                        println("DAEMON_JAVA_HOME=" + System.getProperty("java.home"))
                        println("DAEMON_LANGUAGE_VERSION=" + Runtime.version().feature())
                    }
                }

                %3$s
                """.formatted(RUNTIME_ENTRY, SOURCE_ROOT, ScriptSlot.LAST.in(additions));
    }

    /**
     * The shared adapter domain, one entry per compilation unit, keyed by qualified name, so a test can vary
     * one declaration and rewrite the whole source tree with it.
     *
     * @return a mutable copy of the domain
     */
    public static Map<TypeName, String> domainSources() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        addStatesAndEntity(sources);
        addActionsAndFacade(sources);
        sources.put(UNRELATED, """
                package fx;

                /** A type no marker mentions, kept to prove that cleanup is selective. */
                public final class Unrelated {

                    private Unrelated() {
                    }
                }
                """);
        return sources;
    }

    /** The states, the transitions and the entity of the order graph. */
    private static void addStatesAndEntity(Map<TypeName, String> sources) {
        sources.put(new TypeName("fx.Status"), """
                package fx;

                /** The states an order moves through. */
                public enum Status { NEW, DONE }
                """);
        sources.put(new TypeName("fx.Transition"), """
                package fx;

                /** The identified transitions of the order graph. */
                public enum Transition { APPROVE }
                """);
        sources.put(new TypeName("fx.Order"), """
                package fx;

                import io.github.graphmaquina.annotation.GraphProperty;
                import lombok.Getter;
                import lombok.Setter;

                /** The entity of the graph; Lombok writes the accessors the processor resolves. */
                @Getter
                @Setter
                public final class Order {

                    @GraphProperty
                    private String id = "order";

                    @GraphProperty
                    private Status status = Status.NEW;
                }
                """);
    }

    /** The action host, the reasons and the machine facade of the order graph. */
    private static void addActionsAndFacade(Map<TypeName, String> sources) {
        sources.put(ACTIONS, """
                package fx;

                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;

                /** The action host of the graph. */
                public final class Actions {

                    @GraphAction
                    public ActionOutcome approve(TransitionContext<Order, Status, Transition> context) {
                        return ActionOutcome.ok();
                    }
                }
                """);
        addReasons(sources, new TypeName("fx.OrderRefusal"), """
                APPROVE_FIRST("a new order is approved")
                """);
        sources.put(ORDERS, orders(ORDERS, BoundAction.APPROVE));
    }

    /**
     * Adds {@code type}, an enum of rejection reasons in plain Java whose text is the words of each constant.
     *
     * @param sources the sources the enum joins
     * @param type the name of the enum
     * @param constants its constants in their order, one a line, each with its words
     */
    private static void addReasons(Map<TypeName, String> sources, TypeName type, String constants) {
        sources.put(type, """
                package %1$s;

                import io.github.graphmaquina.api.RejectionReason;

                /** Why a machine of this package refuses a request. */
                public enum %2$s implements RejectionReason {
                %3$s;

                    private final String text;

                    %2$s(String text) {
                        this.text = text;
                    }

                    @Override
                    public String text() {
                        return text;
                    }
                }
                """.formatted(type.packageName(), type.simpleName(), constants.indent(4).stripTrailing()));
    }

    /**
     * The shared adapter domain with {@code fx.Broken} beside it, a declaration javac refuses.
     *
     * @return a mutable copy of the domain, one entry per compilation unit, keyed by qualified name
     */
    public static Map<TypeName, String> brokenDomainSources() {
        Map<TypeName, String> sources = domainSources();
        sources.put(new TypeName("fx.Broken"), """
                package fx;

                /** A declaration javac refuses, so the compilation of this fixture fails. */
                public final class Broken {

                    private final int count = "not a number";
                }
                """);
        return sources;
    }

    /**
     * One facade declaration, so a test can rename the machine or the action it binds and rebuild.
     *
     * @param facade the name of the machine interface, in the package {@code fx}
     * @param action the action the facade's one operation binds
     * @return the source of the facade
     */
    public static String orders(TypeName facade, BoundAction action) {
        return """
                package fx;

                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;

                import static fx.Status.DONE;
                import static fx.Status.NEW;
                import static fx.Transition.APPROVE;

                /** The machine of the fixture. */
                @GenerateGraphApi(reasons = OrderRefusal.class)
                @%1$sGraph.Definition(initial = NEW, terminals = DONE,
                    state = OrderRefs.Status.class, id = OrderRefs.Id.class)
                @%1$sGraph.StatePolicy(state = NEW, otherwise = OrderRefusal.APPROVE_FIRST)
                public interface %1$s extends Machine<Order, Status, Transition> {

                    @%1$sGraph.Transition(id = APPROVE, from = NEW, to = DONE, action = ActionsRefs.%2$s.class)
                    Outcome<Order, Status, Transition> %3$s(Order order);
                }
                """.formatted(facade.simpleName(), action.symbol(), action.operation());
    }

    /**
     * The publication domain of typed recovery, in a package of its own: {@code fxr.Tickets} declares PUBLISH with
     * two {@code recoveries}, a {@code failsOn} type and a fallback, {@code fxr.TicketActions} makes each ticket meet
     * the failure its id names, and {@code fxr.Publications} publishes one ticket per route and prints one line
     * {@code ROUTED <id> <recovery> <state> kind=<kind> cause=<cause>} for each.
     *
     * @return a mutable copy of the domain, one entry per compilation unit, keyed by qualified name
     */
    public static Map<TypeName, String> recoverySources() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        addPublicationVocabulary(sources);
        addProviderExceptions(sources);
        addTicket(sources);
        addTicketActions(sources);
        addReasons(sources, new TypeName("fxr.TicketRefusal"), """
                PUBLISH_FIRST("publish the ticket"),
                RETRY_EXPLICITLY("retry the publication explicitly"),
                CLOSE_REJECTED("close the rejected ticket"),
                CLOSE_AFTER_REVIEW("close after manual review")
                """);
        addPublicationMachine(sources);
        addPublicationProgram(sources);
        return sources;
    }

    /** The states, the transitions and the failure kinds of the publication graph. */
    private static void addPublicationVocabulary(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxr.TicketState"), """
                package fxr;

                /** The states a ticket moves through. */
                public enum TicketState {
                    READY, PUBLISHED, RETRY_PENDING, REJECTED_BY_PROVIDER, INTEGRATION_FAILED, CLOSED
                }
                """);
        sources.put(new TypeName("fxr.TicketChange"), """
                package fxr;

                /** The identified transitions of the publication graph. */
                public enum TicketChange {
                    PUBLISH, SCHEDULE_RETRY, RECORD_REJECTION, MARK_INTEGRATION_FAILED, RETRY, CLOSE
                }
                """);
        sources.put(new TypeName("fxr.PublicationFailures"), """
                package fxr;

                import io.github.graphmaquina.api.FailureKind;

                /** The failure kinds the publication adapter reports. */
                public final class PublicationFailures {

                    private PublicationFailures() {
                    }

                    /** The provider could not take the publication now. */
                    public record Unavailable() implements FailureKind {
                    }

                    /** The provider refused the content. */
                    public record Rejected() implements FailureKind {
                    }
                }
                """);
    }

    /** The exceptions the provider's adapter throws. */
    private static void addProviderExceptions(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxr.ServiceUnavailableException"), """
                package fxr;

                /** Thrown when the provider is temporarily unavailable. */
                public final class ServiceUnavailableException extends RuntimeException {

                    public ServiceUnavailableException(String message) {
                        super(message);
                    }
                }
                """);
        sources.put(new TypeName("fxr.ProviderRejectedException"), """
                package fxr;

                /** Thrown when the provider rejects the request. */
                public final class ProviderRejectedException extends RuntimeException {

                    public ProviderRejectedException(String message) {
                        super(message);
                    }
                }
                """);
        sources.put(new TypeName("fxr.InvalidResponseException"), """
                package fxr;

                /** Thrown when the provider's response cannot be read. */
                public final class InvalidResponseException extends RuntimeException {

                    public InvalidResponseException(String message) {
                        super(message);
                    }
                }
                """);
    }

    /** The entity of the publication graph, and what its id says: the answer its publication gets. */
    private static void addTicket(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxr.ProviderAnswer"), """
                package fxr;

                /** The answers of the provider that make a publication fail. */
                public enum ProviderAnswer { UNAVAILABLE, REJECTED, INVALID }
                """);
        sources.put(new TypeName("fxr.Ticket"), """
                package fxr;

                import io.github.graphmaquina.annotation.GraphProperty;

                /** The entity of the publication graph; its id is the answer its publication gets. */
                public final class Ticket {

                    private final ProviderAnswer id;

                    @GraphProperty
                    private TicketState status = TicketState.READY;

                    public Ticket(ProviderAnswer id) {
                        this.id = id;
                    }

                    @GraphProperty
                    public ProviderAnswer getId() {
                        return id;
                    }

                    public TicketState getStatus() {
                        return status;
                    }

                    public void setStatus(TicketState value) {
                        status = value;
                    }
                }
                """);
    }

    /** The action host of the publication graph: the id of each ticket picks the failure it meets. */
    private static void addTicketActions(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxr.TicketActions"), """
                package fxr;

                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;

                /** The action host of the publication graph: the id of each ticket picks the failure it meets. */
                public final class TicketActions {

                    @GraphAction
                    public ActionOutcome publish(TransitionContext<Ticket, TicketState, TicketChange> context) {
                        return switch (context.entity().getId()) {
                            case UNAVAILABLE -> ActionOutcome.failed(PublicationFailures.Unavailable.class,
                                    "provider unavailable");
                            case REJECTED -> throw new ProviderRejectedException("content rejected");
                            case INVALID -> throw new InvalidResponseException("unreadable response");
                        };
                    }
                }
                """);
    }

    /** The machine whose PUBLISH declares the recoveries. */
    private static void addPublicationMachine(Map<TypeName, String> sources) {
        sources.put(OrderNames.TICKETS, """
                package fxr;

                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;

                import static fxr.TicketState.CLOSED;
                import static fxr.TicketState.INTEGRATION_FAILED;
                import static fxr.TicketState.PUBLISHED;
                import static fxr.TicketState.READY;
                import static fxr.TicketState.REJECTED_BY_PROVIDER;
                import static fxr.TicketState.RETRY_PENDING;

                /** The publication machine: a failure of PUBLISH takes the route its kind or its type selects. */
                @GenerateGraphApi(reasons = TicketRefusal.class)
                @TicketsGraph.Definition(initial = READY, terminals = {PUBLISHED, CLOSED}, allowsCycle = READY,
                    state = TicketRefs.Status.class, id = TicketRefs.Id.class)
                @TicketsGraph.StatePolicy(state = READY, otherwise = TicketRefusal.PUBLISH_FIRST)
                @TicketsGraph.StatePolicy(state = RETRY_PENDING, otherwise = TicketRefusal.RETRY_EXPLICITLY)
                @TicketsGraph.StatePolicy(state = REJECTED_BY_PROVIDER, otherwise = TicketRefusal.CLOSE_REJECTED)
                @TicketsGraph.StatePolicy(state = INTEGRATION_FAILED, otherwise = TicketRefusal.CLOSE_AFTER_REVIEW)
                @TicketsGraph.Transition(id = TicketChange.SCHEDULE_RETRY, from = READY, to = RETRY_PENDING)
                @TicketsGraph.Transition(id = TicketChange.RECORD_REJECTION, from = READY, to = REJECTED_BY_PROVIDER)
                @TicketsGraph.Transition(id = TicketChange.MARK_INTEGRATION_FAILED, from = READY,
                    to = INTEGRATION_FAILED)
                @TicketsGraph.Transition(id = TicketChange.RETRY, from = RETRY_PENDING, to = READY)
                @TicketsGraph.Transition(id = TicketChange.CLOSE, from = {REJECTED_BY_PROVIDER, INTEGRATION_FAILED},
                    to = CLOSED)
                public interface Tickets extends Machine<Ticket, TicketState, TicketChange> {

                    @TicketsGraph.Transition(id = TicketChange.PUBLISH, from = READY, to = PUBLISHED,
                        action = TicketActionsRefs.Publish.class,
                        recoveries = {
                            @TicketsGraph.Recovery(kind = PublicationFailures.Unavailable.class,
                                transition = TicketChange.SCHEDULE_RETRY,
                                failsOn = ServiceUnavailableException.class),
                            @TicketsGraph.Recovery(kind = PublicationFailures.Rejected.class,
                                transition = TicketChange.RECORD_REJECTION,
                                failsOn = ProviderRejectedException.class)},
                        failsOn = InvalidResponseException.class,
                        onFailure = TicketChange.MARK_INTEGRATION_FAILED)
                    Outcome<Ticket, TicketState, TicketChange> publish(Ticket ticket);
                }
                """);
    }

    /** The program that publishes one ticket per route. */
    private static void addPublicationProgram(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxr.Publications"), """
                package fxr;

                import io.github.graphmaquina.api.Outcome;
                import io.github.graphmaquina.runtime.StateMachines;

                /** Publishes one ticket per declared route and prints where the failure of each one took it. */
                public final class Publications {

                    private Publications() {
                    }

                    public static void main(String[] arguments) {
                        Tickets tickets = new TicketsRuntime(
                                StateMachines.from(TicketsRuntime.graph(new TicketActions()))
                                        .state(Ticket::getStatus, Ticket::setStatus)
                                        .build());
                        for (ProviderAnswer id : ProviderAnswer.values()) {
                            Ticket ticket = new Ticket(id);
                            Outcome<Ticket, TicketState, TicketChange> outcome = tickets.publish(ticket);
                            Outcome.Failed<Ticket, TicketState, TicketChange> failed = outcome.asFailed()
                                    .orElseThrow(() -> new IllegalStateException(id + " was not routed: " + outcome));
                            if (ticket.getStatus() != failed.movedTo()) {
                                throw new IllegalStateException(id + " moved to " + failed.movedTo()
                                        + " but the ticket is " + ticket.getStatus());
                            }
                            String kind = failed.failureKind().map(Class::getSimpleName).orElse("none");
                            String cause = failed.cause()
                                    .map((Throwable error) -> error.getClass().getSimpleName())
                                    .orElse("none");
                            System.out.println("ROUTED " + id + " " + failed.failureTransition() + " "
                                    + failed.movedTo() + " kind=" + kind + " cause=" + cause);
                        }
                    }
                }
                """);
    }

    /**
     * The billing domain of sub-machines, in a package of its own: {@code fxs.Bookings} binds {@code fxs.Payments} in
     * two states, {@code DEPOSIT} and {@code BALANCE}, and finds the booking of each payment through a lookup of
     * {@code fxs.Ledger}, an instance host; {@code fxs.Billing} is the set of both machines. {@code fxs.Bookkeeping}
     * books a stay, captures its deposit and its balance, captures the deposit of a booking that was never booked,
     * and prints one line {@code BILLING <call> <status> ...} per call, then one {@code BILLING states ...} line.
     *
     * @return a mutable copy of the domain, one entry per compilation unit, keyed by qualified name
     */
    public static Map<TypeName, String> submachineSources() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        addPaymentAndBookingStates(sources);
        addPaymentEntity(sources);
        addBookingEntity(sources);
        addLedger(sources);
        addReasons(sources, new TypeName("fxs.PaymentRefusal"), """
                CAPTURED_OR_DECLINED("a payment is captured or declined")
                """);
        addPaymentMachine(sources);
        addReasons(sources, new TypeName("fxs.BookingRefusal"), """
                REQUEST_FIRST("a booking is requested first"),
                DEPOSIT_DECIDES("the deposit decides"),
                BALANCE_DECIDES("the balance decides")
                """);
        addBookingMachine(sources);
        addBillingSet(sources);
        sources.put(new TypeName("fxs.Bookkeeping"), BOOKKEEPING);
        return sources;
    }

    /** The states and the identified transitions of the payment and booking graphs. */
    private static void addPaymentAndBookingStates(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxs.PaymentStatus"), """
                package fxs;

                /** The states a payment moves through. */
                public enum PaymentStatus { PENDING, CAPTURED, DECLINED }
                """);
        sources.put(new TypeName("fxs.PaymentTransition"), """
                package fxs;

                /** The identified transitions of the payment graph. */
                public enum PaymentTransition { CAPTURE, DECLINE }
                """);
        sources.put(new TypeName("fxs.BookingStatus"), """
                package fxs;

                /** The states a booking moves through. */
                public enum BookingStatus { REQUESTED, DEPOSIT, BALANCE, CONFIRMED, CANCELLED }
                """);
        sources.put(new TypeName("fxs.BookingTransition"), """
                package fxs;

                /** The identified transitions of the booking graph. */
                public enum BookingTransition { BOOK, DEPOSIT_PAID, BALANCE_PAID, DECLINE }
                """);
    }

    /** The entity of the payment graph, the sub-machine. */
    private static void addPaymentEntity(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxs.Payment"), """
                package fxs;

                import io.github.graphmaquina.annotation.GraphProperty;

                /** The entity of the payment graph, the sub-machine; it knows no booking. */
                public final class Payment {

                    private final String id;

                    @GraphProperty
                    private PaymentStatus status = PaymentStatus.PENDING;

                    public Payment(String id) {
                        this.id = id;
                    }

                    @GraphProperty
                    public String id() {
                        return id;
                    }

                    public PaymentStatus status() {
                        return status;
                    }

                    public void status(PaymentStatus value) {
                        status = value;
                    }

                    @Override
                    public String toString() {
                        return id;
                    }
                }
                """);
    }

    /** The entity of the booking graph, the parent. */
    private static void addBookingEntity(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxs.Booking"), """
                package fxs;

                import io.github.graphmaquina.annotation.GraphProperty;
                import java.util.Optional;

                /** The entity of the booking graph, the parent: it holds its deposit and its balance. */
                public final class Booking {

                    private final String id;

                    @GraphProperty
                    private BookingStatus status = BookingStatus.REQUESTED;

                    private final Payment deposit;

                    private final Payment balance;

                    public Booking(String id, Payment deposit, Payment balance) {
                        this.id = id;
                        this.deposit = deposit;
                        this.balance = balance;
                    }

                    @GraphProperty
                    public String id() {
                        return id;
                    }

                    public BookingStatus status() {
                        return status;
                    }

                    public void status(BookingStatus value) {
                        status = value;
                    }

                    @GraphProperty
                    public Optional<Payment> deposit() {
                        return Optional.of(deposit);
                    }

                    @GraphProperty
                    public Optional<Payment> balance() {
                        return Optional.of(balance);
                    }
                }
                """);
    }

    /** The lookup host that finds the booking of a payment. */
    private static void addLedger(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxs.Ledger"), """
                package fxs;

                import io.github.graphmaquina.annotation.GraphLookup;
                import java.util.HashMap;
                import java.util.Map;
                import java.util.Optional;

                /** The lookup host: it finds the booking a payment is the deposit or the balance of. */
                public final class Ledger {

                    private final Map<String, Booking> deposits = new HashMap<>();

                    private final Map<String, Booking> balances = new HashMap<>();

                    public void register(Booking booking) {
                        deposits.put(booking.deposit().orElseThrow().id(), booking);
                        balances.put(booking.balance().orElseThrow().id(), booking);
                    }

                    @GraphLookup
                    public Optional<Booking> depositOf(Payment payment) {
                        return Optional.ofNullable(deposits.get(payment.id()));
                    }

                    @GraphLookup
                    public Optional<Booking> balanceOf(Payment payment) {
                        return Optional.ofNullable(balances.get(payment.id()));
                    }
                }
                """);
    }

    /** The payment machine, the child. */
    private static void addPaymentMachine(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxs.Payments"), """
                package fxs;

                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;

                import static fxs.PaymentStatus.CAPTURED;
                import static fxs.PaymentStatus.DECLINED;
                import static fxs.PaymentStatus.PENDING;
                import static fxs.PaymentTransition.CAPTURE;
                import static fxs.PaymentTransition.DECLINE;

                /** The payment machine, the child: it ends captured or declined. */
                @GenerateGraphApi(reasons = PaymentRefusal.class)
                @PaymentsGraph.Definition(initial = PENDING, terminals = {CAPTURED, DECLINED},
                    state = PaymentRefs.Status.class, id = PaymentRefs.Id.class)
                @PaymentsGraph.StatePolicy(state = PENDING, otherwise = PaymentRefusal.CAPTURED_OR_DECLINED)
                public interface Payments extends Machine<Payment, PaymentStatus, PaymentTransition> {

                    @PaymentsGraph.Transition(id = CAPTURE, from = PENDING, to = CAPTURED)
                    Outcome<Payment, PaymentStatus, PaymentTransition> capture(Payment payment);

                    @PaymentsGraph.Transition(id = DECLINE, from = PENDING, to = DECLINED)
                    Outcome<Payment, PaymentStatus, PaymentTransition> decline(Payment payment);
                }
                """);
    }

    /** The booking machine, the parent. */
    private static void addBookingMachine(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxs.Bookings"), """
                package fxs;

                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.annotation.GraphPeers;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;

                import static fxs.BookingStatus.BALANCE;
                import static fxs.BookingStatus.CANCELLED;
                import static fxs.BookingStatus.CONFIRMED;
                import static fxs.BookingStatus.DEPOSIT;
                import static fxs.BookingStatus.REQUESTED;
                import static fxs.BookingTransition.BALANCE_PAID;
                import static fxs.BookingTransition.BOOK;
                import static fxs.BookingTransition.DECLINE;
                import static fxs.BookingTransition.DEPOSIT_PAID;

                /**
                 * The booking machine, the parent: its deposit runs in DEPOSIT and its balance in BALANCE, and the end
                 * of each payment selects the exit of its node.
                 */
                @GenerateGraphApi(reasons = BookingRefusal.class)
                @GraphPeers(Payments.class)
                @BookingsGraph.Definition(initial = REQUESTED, terminals = {CONFIRMED, CANCELLED},
                    state = BookingRefs.Status.class, id = BookingRefs.Id.class)
                @BookingsGraph.StatePolicy(state = REQUESTED, otherwise = BookingRefusal.REQUEST_FIRST)
                @BookingsGraph.StatePolicy(state = DEPOSIT, otherwise = BookingRefusal.DEPOSIT_DECIDES)
                @BookingsGraph.StatePolicy(state = BALANCE, otherwise = BookingRefusal.BALANCE_DECIDES)
                @BookingsGraph.Transition(id = DEPOSIT_PAID, from = DEPOSIT, to = BALANCE)
                @BookingsGraph.Transition(id = BALANCE_PAID, from = BALANCE, to = CONFIRMED)
                @BookingsGraph.Transition(id = DECLINE, from = {DEPOSIT, BALANCE}, to = CANCELLED)
                @BookingsPayments.Submachine(state = DEPOSIT, child = BookingRefs.Deposit.class,
                    parentLookup = LedgerRefs.DepositOf.class,
                    exits = {@BookingsPayments.Exit(on = PaymentStatus.CAPTURED, transition = DEPOSIT_PAID),
                             @BookingsPayments.Exit(on = PaymentStatus.DECLINED, transition = DECLINE)})
                @BookingsPayments.Submachine(state = BALANCE, child = BookingRefs.Balance.class,
                    parentLookup = LedgerRefs.BalanceOf.class,
                    exits = {@BookingsPayments.Exit(on = PaymentStatus.CAPTURED, transition = BALANCE_PAID),
                             @BookingsPayments.Exit(on = PaymentStatus.DECLINED, transition = DECLINE)})
                public interface Bookings extends Machine<Booking, BookingStatus, BookingTransition> {

                    @BookingsGraph.Transition(id = BOOK, from = REQUESTED, to = DEPOSIT)
                    Outcome<Booking, BookingStatus, BookingTransition> book(Booking booking);
                }
                """);
    }

    /** The set of both machines. */
    private static void addBillingSet(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxs.Billing"), """
                package fxs;

                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;

                /** The set of both machines, which builds the payment definition once for both bindings. */
                @StateGraphs
                public interface Billing extends Machines {

                    Bookings bookings();

                    Payments payments();
                }
                """);
    }

    /** A self-contained domain for the test source set, in a package of its own. */
    static Map<TypeName, String> testDomain() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        addTicketVocabulary(sources);
        addTicketMachine(sources);
        return sources;
    }

    /** The states, the transitions and the entity of the test graph. */
    private static void addTicketVocabulary(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxt.Level"), """
                package fxt;

                /** The states a ticket moves through. */
                public enum Level { OPEN, CLOSED }
                """);
        sources.put(new TypeName("fxt.Step"), """
                package fxt;

                /** The identified transitions of the ticket graph. */
                public enum Step { RESOLVE }
                """);
        sources.put(new TypeName("fxt.Ticket"), """
                package fxt;

                import io.github.graphmaquina.annotation.GraphProperty;

                /** The entity of the test graph, with hand-written accessors. */
                public final class Ticket {

                    @GraphProperty
                    private Level status = Level.OPEN;

                    @GraphProperty
                    public String getId() {
                        return "ticket";
                    }

                    public Level getStatus() {
                        return status;
                    }

                    public void setStatus(Level value) {
                        status = value;
                    }
                }
                """);
    }

    /** The action host, the reasons and the machine of the test graph. */
    private static void addTicketMachine(Map<TypeName, String> sources) {
        sources.put(new TypeName("fxt.TicketActions"), """
                package fxt;

                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;

                /** The action host of the test graph. */
                public final class TicketActions {

                    @GraphAction
                    public ActionOutcome resolve(TransitionContext<Ticket, Level, Step> context) {
                        return ActionOutcome.ok();
                    }
                }
                """);
        addReasons(sources, new TypeName("fxt.TicketRefusal"), """
                RESOLVE_FIRST("an open ticket is resolved")
                """);
        sources.put(new TypeName("fxt.Tickets"), """
                package fxt;

                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;

                import static fxt.Level.CLOSED;
                import static fxt.Level.OPEN;
                import static fxt.Step.RESOLVE;

                /** The machine of the test source set. */
                @GenerateGraphApi(reasons = TicketRefusal.class)
                @TicketsGraph.Definition(initial = OPEN, terminals = CLOSED,
                    state = TicketRefs.Status.class, id = TicketRefs.Id.class)
                @TicketsGraph.StatePolicy(state = OPEN, otherwise = TicketRefusal.RESOLVE_FIRST)
                public interface Tickets extends Machine<Ticket, Level, Step> {

                    @TicketsGraph.Transition(id = RESOLVE, from = OPEN, to = CLOSED,
                        action = TicketActionsRefs.Resolve.class)
                    Outcome<Ticket, Level, Step> resolve(Ticket ticket);
                }
                """);
    }

    /**
     * The sources of one project of the cross-module builds, kept once as package roots in the processor's test
     * resources, whose directory the build names in the system property {@value #CROSS_MODULE}: {@code producer}
     * holds the payments and the items, {@code consumer} the bookings, the orders, their set and
     * {@code app.Scenario}; {@code refusals} holds the reasons of the loans, {@code loans} their machine and
     * {@code desk} the {@code app.Scenario} that reads its refusals. Each {@code .java} file is keyed by its
     * qualified name, its path relative to the project's root without the extension, in sorted order.
     *
     * @param project the project, any but the three a test writes itself: {@link CrossModuleProject#DOMAIN},
     *     {@link CrossModuleProject#UNUSED} and {@link CrossModuleProject#FIXED}
     * @return a mutable copy of that project's sources
     */
    @SneakyThrows
    static Map<TypeName, String> crossModuleSources(CrossModuleProject project) {
        Path root = Path.of(requireProperty(CROSS_MODULE)).resolve(project.directory());
        Map<TypeName, String> sources = new LinkedHashMap<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : walk.filter(TypeName::isSource).sorted().toList()) {
                sources.put(TypeName.ofSource(root.relativize(file)), Files.readString(file, StandardCharsets.UTF_8));
            }
        }
        return sources;
    }

    /**
     * Writes {@code sources} under {@code src/main/java}, one file per qualified name, replacing whatever the
     * main source root held before, which is what editing a source tree does.
     *
     * @param sources the compilation units, keyed by qualified name
     * @throws IOException if the sources cannot be written
     */
    public void writeSources(Map<TypeName, String> sources) throws IOException {
        writeSources(sources, StandardCharsets.UTF_8);
    }

    /**
     * The same, with every source written in {@code encoding}, as a project that declares that encoding keeps them.
     *
     * @param sources the compilation units, keyed by qualified name
     * @param encoding the encoding the files are written in
     * @throws IOException if the sources cannot be written
     */
    public void writeSources(Map<TypeName, String> sources, Charset encoding) throws IOException {
        Path root = directory.resolve(MAIN_SOURCES);
        deleteRecursively(root);
        Files.createDirectories(root);
        for (Map.Entry<TypeName, String> source : sources.entrySet()) {
            write(root, source.getKey(), source.getValue(), encoding);
        }
    }

    /**
     * Writes one compilation unit under {@code src/test/java}.
     *
     * @param type the qualified name of the type
     * @param content the source text
     * @throws IOException if the source cannot be written
     */
    public void writeTestSource(TypeName type, String content) throws IOException {
        write(Files.createDirectories(directory.resolve("src/test/java")), type, content,
                StandardCharsets.UTF_8);
    }

    private static void write(Path root, TypeName type, String content, Charset encoding) throws IOException {
        Path file = root.resolve(type.sourceFile());
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, encoding);
    }

    /**
     * Replaces the sources with the one type that carries no StateGraph marker, so the next build generates no
     * vocabulary and publishes an empty index while still compiling the project.
     *
     * @throws IOException if the sources cannot be rewritten
     */
    public void removeAllStateGraphDeclarations() throws IOException {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(UNRELATED, domainSources().get(UNRELATED));
        writeSources(sources);
    }

    /**
     * Writes {@code lib/dep.jar}, a dependency whose only StateGraph content is the index it publishes, so a
     * test can change that resource alone and watch the generation react to it. The index is of the current
     * schema and of this very tool version, which is what a coordinated producer publishes.
     *
     * @param compilationId the identity the published index claims
     * @throws IOException if the jar cannot be written
     */
    public void writeDependencyJar(CompilationId compilationId) throws IOException {
        writeDependencyJar(compilationId, SCHEMA_VERSION, VERSION);
    }

    /**
     * The same dependency, publishing an index of {@code schemaVersion} written by {@code toolVersion}, so a
     * test can present a producer this tool must refuse instead of interpret.
     *
     * @param compilationId the identity the published index claims
     * @param schemaVersion the schema the index declares
     * @param toolVersion the tool version the index claims to have been written by
     * @throws IOException if the jar cannot be written
     */
    public void writeDependencyJar(CompilationId compilationId, int schemaVersion, PluginVersion toolVersion)
            throws IOException {
        Path jar = Files.createDirectories(directory.resolve("lib")).resolve("dep.jar");
        String index = """
                {
                  "schemaVersion": %d,
                  "toolVersion": "%s",
                  "compilationId": "%s",
                  "model": {
                    "graphs": [],
                    "symbols": []
                  },
                  "annotationTypes": []
                }
                """.formatted(schemaVersion, toolVersion, compilationId);
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar), StandardCharsets.UTF_8)) {
            out.putNextEntry(new ZipEntry(EXPORTS.name()));
            out.write(index.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
    }

    /**
     * Runs a build expected to succeed.
     *
     * @param arguments the Gradle command-line arguments
     * @return the build result
     */
    public BuildResult run(BuildArgument... arguments) {
        return runner(arguments).build();
    }

    /**
     * Runs a build expected to fail.
     *
     * @param arguments the Gradle command-line arguments
     * @return the build result
     */
    public BuildResult runFailing(BuildArgument... arguments) {
        return runner(arguments).buildAndFail();
    }

    private GradleRunner runner(BuildArgument... arguments) {
        GradleRunner runner = GradleRunner.create()
                .withProjectDir(directory.toFile())
                .withArguments(Stream.of(arguments).map(BuildArgument::argument).toList());
        return pluginOrigin == PluginOrigin.INJECTED ? runner.withPluginClasspath() : runner;
    }

    /**
     * The version every StateGraph artifact of the fixture repository is published under, which is also the
     * tool version a coordinated producer's index claims.
     *
     * @return the version this build resolved
     */
    public static PluginVersion version() {
        return VERSION;
    }

    /**
     * The fixture's project directory.
     *
     * @return the project directory
     */
    public Path projectDirectory() {
        return directory;
    }

    /**
     * Whether {@code relativePath} exists under the project directory.
     *
     * @param relativePath a path relative to the project directory
     * @return {@code true} if the file or directory exists
     */
    public boolean exists(Path relativePath) {
        return Files.exists(directory.resolve(relativePath));
    }

    /**
     * Whether the project's jar carries {@code entry}.
     *
     * @param entry the jar entry name
     * @return {@code true} if the jar declares that entry
     */
    public boolean jarContains(ArchiveEntry entry) {
        return jarEntries().contains(entry.name());
    }

    /**
     * Whether the jar carries any binary the sealed inventory of the main compilation excluded, which is the
     * compilation carrier the generator emits for every run.
     *
     * @return {@code true} if one of the excluded binaries reached the jar
     * @throws IllegalStateException if the sealed inventory excluded no binary, which leaves nothing to look for
     */
    public boolean jarContainsGraphCompilationCarrier() {
        List<String> entries = jarEntries();
        return excludedBinaries().stream().anyMatch(entries::contains);
    }

    /**
     * The simple names of the binaries the sealed inventory of the main compilation excluded, which name the
     * compilation carrier in whatever package the generator emitted it.
     *
     * @return the simple names, never none
     * @throws IllegalStateException if the sealed inventory excluded no binary, which leaves nothing to look for
     */
    public List<String> carrierNames() {
        return excludedBinaries().stream()
                .map((String binary) -> binary.substring(binary.lastIndexOf('/') + 1, binary.lastIndexOf('.')))
                .toList();
    }

    /** The binaries the sealed inventory of the main compilation excluded, relative to the classes directory. */
    private List<String> excludedBinaries() {
        JsonObject inventory = readJson(workDirectory(FixtureSourceSet.MAIN).resolve(INVENTORY_FILE));
        JsonArray excluded = inventory.getAsJsonArray("excludedBinaries");
        if (excluded.isEmpty()) {
            throw new IllegalStateException("the sealed inventory excluded no binary, so this fixture cannot"
                    + " tell where the carrier went");
        }
        return excluded.asList().stream().map(JsonElement::getAsString).toList();
    }

    /**
     * Whether any entry of the project's runtime classpath carries {@code fragment} in its file name, as the
     * fixture's own reporting task prints it.
     *
     * @param fragment the fragment to look for
     * @return {@code true} if a runtime entry matches
     */
    public boolean runtimeClasspathContains(String fragment) {
        for (String line : run(FixtureTask.PRINT_RUNTIME_CLASSPATH).getOutput().lines().toList()) {
            if (line.startsWith(RUNTIME_ENTRY) && line.substring(RUNTIME_ENTRY.length()).contains(fragment)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The source directories the {@code main} source set declares, as the project model reports them — which is
     * what an IDE import and every consumer of {@code sourceSets.main.java} read.
     *
     * @return the absolute paths of the source roots, sorted
     */
    public List<String> mainSourceRoots() {
        List<String> roots = new ArrayList<>();
        for (String line : run(FixtureTask.PRINT_SOURCE_ROOTS).getOutput().lines().toList()) {
            if (line.startsWith(SOURCE_ROOT)) {
                roots.add(line.substring(SOURCE_ROOT.length()));
            }
        }
        return List.copyOf(roots);
    }

    /**
     * The compiler arguments {@code compileTestJava} runs with, argument providers included, as the fixture's
     * own reporting task prints them. Only the build of {@link #plainJUnitTests} declares that task.
     *
     * @return the effective compiler arguments of the test compilation
     */
    public List<String> testCompilerArguments() {
        List<String> arguments = new ArrayList<>();
        for (String line : run(FixtureTask.PRINT_TEST_COMPILER_ARGS).getOutput().lines().toList()) {
            if (line.startsWith(TEST_COMPILER_ARG)) {
                arguments.add(line.substring(TEST_COMPILER_ARG.length()));
            }
        }
        return List.copyOf(arguments);
    }

    /**
     * The names the index published inside the jar exports: every machine facade and every symbol.
     *
     * @return the exported names, in the order the index declares them
     */
    public List<String> localExports() {
        return exportsOf(readJarJson(EXPORTS));
    }

    /**
     * The same, for an index published at {@code relativePath} under the project directory, so a test can read
     * the index of a source set that is never packaged.
     *
     * @param relativePath the path of the published index, relative to the project directory
     * @return the exported names, in the order the index declares them
     */
    public List<String> localExportsOf(Path relativePath) {
        return exportsOf(readJson(directory.resolve(relativePath)));
    }

    /**
     * The {@code origin.path} the index the project's jar publishes gives the machine {@code facade}: the path of its
     * source, relative to the project directory.
     *
     * @param facade the qualified name of the machine's facade
     * @return the published origin path
     * @throws IllegalStateException if that index declares no such machine
     */
    public String publishedOrigin(TypeName facade) {
        JsonObject model = readJarJson(EXPORTS).getAsJsonObject(IndexField.MODEL.key());
        for (JsonElement graph : model.getAsJsonArray(IndexField.GRAPHS.key())) {
            JsonObject machine = graph.getAsJsonObject();
            if (facade.value().equals(machine.get(IndexField.FACADE.key()).getAsString())) {
                return machine.getAsJsonObject(IndexField.ORIGIN.key()).get(IndexField.PATH.key()).getAsString();
            }
        }
        throw new IllegalStateException("the index the jar publishes declares no machine " + facade);
    }

    private static List<String> exportsOf(JsonObject index) {
        JsonObject model = index.getAsJsonObject(IndexField.MODEL.key());
        List<String> exports = new ArrayList<>();
        for (JsonElement graph : model.getAsJsonArray(IndexField.GRAPHS.key())) {
            exports.add(graph.getAsJsonObject().get(IndexField.FACADE.key()).getAsString());
        }
        for (JsonElement symbol : model.getAsJsonArray(IndexField.SYMBOLS.key())) {
            exports.add(symbol.getAsJsonObject().get(IndexField.QUALIFIED_NAME.key()).getAsString());
        }
        return List.copyOf(exports);
    }

    /**
     * Whether the compilation of {@code sourceSet} left a sealed inventory: the final one is there and no
     * pending one is.
     *
     * @param sourceSet the source set
     * @return {@code true} if the inventory is sealed
     */
    public boolean inventoryIsSealed(FixtureSourceSet sourceSet) {
        Path work = workDirectory(sourceSet);
        return Files.isRegularFile(work.resolve(INVENTORY_FILE))
                && !Files.exists(work.resolve("owned-outputs.pending.json"));
    }

    /**
     * The request the generation task of {@code sourceSet} wrote, as a JSON object.
     *
     * @param sourceSet the source set
     * @return the parsed request
     */
    public JsonObject request(FixtureSourceSet sourceSet) {
        return readJson(workDirectory(sourceSet).resolve(REQUEST_FILE));
    }

    private Path workDirectory(FixtureSourceSet sourceSet) {
        return directory.resolve(sourceSet.workDirectory());
    }

    /**
     * The identities of the dependency indexes the annotation manifest of {@code sourceSet} carries: the indexes
     * the generation read from the compile classpath of that source set.
     *
     * @param sourceSet the source set
     * @return the compilation identities, in the order the manifest lists them
     */
    public List<String> manifestDependencies(FixtureSourceSet sourceSet) {
        JsonObject manifest = readJson(workDirectory(sourceSet).resolve("annotation-manifest.json"));
        List<String> identities = new ArrayList<>();
        for (JsonElement dependency : manifest.getAsJsonArray("dependencies")) {
            identities.add(dependency.getAsJsonObject().get("compilationId").getAsString());
        }
        return List.copyOf(identities);
    }

    /** The names of every entry of the project's jar. */
    private List<String> jarEntries() {
        return archiveEntries(directory.relativize(jar()));
    }

    /**
     * The names of every entry of the archive at {@code relativePath}, such as the sources jar or the javadoc jar
     * a build assembles beside the binary one.
     *
     * @param relativePath the path of the archive, relative to the project directory
     * @return the entry names, in the order the archive lists them
     */
    @SneakyThrows
    public List<String> archiveEntries(Path relativePath) {
        List<String> entries = new ArrayList<>();
        try (ZipFile jar = new ZipFile(directory.resolve(relativePath).toFile(), StandardCharsets.UTF_8)) {
            for (ZipEntry entry : jar.stream().toList()) {
                entries.add(entry.getName());
            }
        }
        return entries;
    }

    /** Reads one jar entry as a JSON object. */
    @SneakyThrows
    private JsonObject readJarJson(ArchiveEntry entry) {
        try (ZipFile jar = new ZipFile(jar().toFile(), StandardCharsets.UTF_8)) {
            ZipEntry found = jar.getEntry(entry.name());
            if (found == null) {
                throw new IllegalStateException("the jar " + jar().getFileName() + " carries no " + entry);
            }
            try (InputStream stream = jar.getInputStream(found);
                    Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        }
    }

    @SneakyThrows
    private static JsonObject readJson(Path file) {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    /**
     * The single jar the project's {@code jar} task produces.
     *
     * @return the path of the jar
     */
    public Path jar() {
        return directory.resolve("build/libs/fixture-1.0.0.jar");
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

    /**
     * The named system property, which the build always sets for this test JVM.
     *
     * @param name the property name
     * @return its value
     */
    private static String requireProperty(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("The build must set the system property " + name);
        }
        return value;
    }

    /** Where a fixture build gets the StateGraph plugin from. */
    @Getter
    @RequiredArgsConstructor
    private enum PluginOrigin {

        /** TestKit injects the plugin under development, so the build script names no version. */
        INJECTED(""),

        /** The build resolves the published plugin, by the version its script names. */
        PUBLISHED(" version \"" + VERSION + "\"");

        /** What follows the id of the plugin in the {@code plugins} block. */
        private final String versionClause;
    }

    /** The Java plugin a build script applies, by the Kotlin DSL accessor of each. */
    @Getter
    @RequiredArgsConstructor
    private enum JavaAccessor {

        /** Applied by every fixture but a library producer. */
        JAVA("java"),

        /** Applied by a library module. */
        JAVA_LIBRARY("`java-library`");

        private final String spelling;
    }

    /** Where a build script takes Kotlin DSL of its own. */
    private enum ScriptSlot {

        /** Before the {@code dependencies} block. */
        BEFORE_DEPENDENCIES,

        /** At the end of the {@code dependencies} block. */
        TEST_DEPENDENCIES,

        /** After everything else. */
        LAST;

        /** What {@code additions} hold for this slot, nothing by default. */
        private String in(Map<ScriptSlot, String> additions) {
            return additions.getOrDefault(this, "");
        }
    }
}
