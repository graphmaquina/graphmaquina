package io.github.graphmaquina.gradle;

import com.google.gson.JsonElement;

import io.github.graphmaquina.diagnostic.DiagnosticCode;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static io.github.graphmaquina.gradle.FixtureSourceSet.MAIN;
import static io.github.graphmaquina.gradle.FixtureTask.CLASSES;
import static io.github.graphmaquina.gradle.FixtureTask.COMPILE_JAVA;
import static io.github.graphmaquina.gradle.FixtureTask.COMPILE_TEST_JAVA;
import static io.github.graphmaquina.gradle.FixtureTask.GENERATE;
import static io.github.graphmaquina.gradle.FixtureTask.GENERATE_TEST;
import static io.github.graphmaquina.gradle.FixtureTask.JAR;
import static io.github.graphmaquina.gradle.GradleOption.CONFIGURATION_CACHE;
import static io.github.graphmaquina.gradle.GradleOption.REFRESH_DEPENDENCIES;
import static io.github.graphmaquina.gradle.GradleOption.STACKTRACE;
import static io.github.graphmaquina.gradle.OrderNames.APPROVE_CLASS;
import static io.github.graphmaquina.gradle.OrderNames.ORDERS;
import static io.github.graphmaquina.gradle.OrderNames.ORDERS_GRAPH;
import static io.github.graphmaquina.gradle.OrderNames.ORDERS_RUNTIME;
import static io.github.graphmaquina.gradle.OrderNames.UNRELATED_CLASS;
import static io.github.graphmaquina.gradle.PluginFixture.FIXTURE_REPOSITORY;
import static io.github.graphmaquina.gradle.PluginFixture.MAIN_EXPORTS;
import static io.github.graphmaquina.gradle.PluginFixture.testDomain;
import static io.github.graphmaquina.gradle.RequestField.PROCESSOR_SOURCES_OUTPUT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Functional tests driving the StateGraph Gradle plugin through TestKit over the shared adapter domain: one
 * clean build, and the lifecycle regressions a build that keeps generating, compiling and publishing must hold.
 */
class StateGraphPluginFunctionalTest {

    /** The published index of the test compilation, beside its own classes. */
    private static final Path TEST_EXPORTS = Path.of("build/classes/java/test/META-INF/graphmaquina/exports.json");

    /** The package the generator emits the carrier of every compilation into, as an archive path. */
    private static final String CARRIER_PACKAGE = "io/github/graphmaquina/generated/bootstrap/";

    /** The compilation that publishes the dependency of a test. */
    private static final CompilationId LIBRARY = new CompilationId("dep:library:main");

    /** What a test says when a compilation that takes no part has a generation in its task graph. */
    private static final String NO_GENERATION_WIRED = "no generation is wired into that compilation";

    @TempDir
    Path tempDirectory;

    @Test
    void appliesWithoutPublishingTheRootBuild() throws IOException {
        PluginFixture fixture = PluginFixture.applicationOnly(tempDirectory);
        BuildResult result = fixture.run(FixtureTask.TASKS, GradleOption.ALL, STACKTRACE);
        assertTrue(result.getOutput().contains("generateStateGraphApi"));
        assertTrue(result.getOutput().contains("generateTestStateGraphApi"));
    }

    /**
     * The jar carries the compiled vocabulary, an index that publishes the exports of this compilation alone and no
     * compilation carrier, while neither the generator nor the processor reaches the runtime classpath. The project
     * depends on the jar of another StateGraph compilation, whose index the generation reads as a dependency, as the
     * annotation manifest shows, so an index that published more than the exports of this compilation would show it.
     */
    @Test
    void compilesGeneratedVocabularyAndPublishesOnlyLocalExports() throws IOException {
        PluginFixture producer = PluginFixture.basic(
                Files.createDirectories(tempDirectory.resolve("producer")), FIXTURE_REPOSITORY);
        producer.run(JAR);
        PluginFixture fixture = PluginFixture.basic(
                Files.createDirectories(tempDirectory.resolve("consumer")), FIXTURE_REPOSITORY);
        fixture.moveToTheGroupOfAConsumer();
        fixture.writeSources(testDomain());
        fixture.writeFile(PluginFixture.PRODUCER_JAR, Files.readAllBytes(producer.jar()));

        BuildResult result = fixture.run(FixtureTask.CLEAN, JAR, STACKTRACE);

        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        assertEquals(List.of("fx.build:fixture:main"), fixture.manifestDependencies(MAIN));
        assertEquals(List.of("fxt.Tickets", "fxt.TicketActionsRefs.Resolve", "fxt.TicketRefs.Id",
                "fxt.TicketRefs.Status"), fixture.localExports());
        assertTrue(fixture.jarContains(new ArchiveEntry("fxt/TicketsGraph.class")));
        assertFalse(fixture.jarContainsGraphCompilationCarrier());
        assertFalse(fixture.runtimeClasspathContains("graphmaquina-codegen"));
        assertFalse(fixture.runtimeClasspathContains("graphmaquina-processor"));
    }

    /**
     * The published artifacts are enough on their own: a build that declares {@code id("io.github.graphmaquina")}
     * with an explicit version resolves the plugin marker and the plugin jar from the repository, with nothing
     * injected by TestKit, and produces the same jar — typed vocabulary, published index, no compilation carrier.
     *
     * <p>{@code --refresh-dependencies} is deliberate: the plugin is republished under the same version
     * before every run, and without it Gradle may keep serving a build it cached earlier.</p>
     */
    @Test
    void publishedPluginMarkerResolves() throws IOException {
        PluginFixture fixture = PluginFixture.publishedPlugin(tempDirectory, FIXTURE_REPOSITORY);

        BuildResult result = fixture.run(JAR, REFRESH_DEPENDENCIES, STACKTRACE);

        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(fixture.jarContains(ORDERS_GRAPH));
        assertTrue(fixture.jarContains(OrderNames.STATUS_CLASS));
        assertTrue(fixture.jarContains(APPROVE_CLASS));
        assertTrue(fixture.jarContains(ORDERS_RUNTIME));
        assertTrue(fixture.jarContains(new ArchiveEntry("fx/OrdersGraph$Transition.class")));
        assertEquals(List.of("fx.Orders", "fx.ActionsRefs.Approve", "fx.OrderRefs.Id", "fx.OrderRefs.Status"),
                fixture.localExports());
        assertFalse(fixture.jarContainsGraphCompilationCarrier());
    }

    /**
     * The generated vocabulary is a source root of the source set, not extra source handed to the compile task:
     * that is the only form an IDE import, javadoc or a sources jar reads. The generator itself must still not
     * see it, or every build would hand javac the units it wrote twice and parse its own output as originals.
     */
    @Test
    void registersGeneratedSourcesInTheSourceSet() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);

        List<String> roots = fixture.mainSourceRoots();

        assertTrue(roots.stream().anyMatch(root ->
                Path.of(root).endsWith(PluginFixture.MAIN_SOURCES)), roots.toString());
        assertTrue(roots.stream().anyMatch(root ->
                root.endsWith("/build/generated/sources/graphmaquina/main")), roots.toString());

        BuildResult result = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        List<String> requested = new ArrayList<>();
        for (JsonElement source : fixture.request(MAIN).getAsJsonArray(RequestField.SOURCES.key())) {
            requested.add(source.getAsString());
        }
        assertEquals(1, requested.size(), requested.toString());
        assertTrue(Path.of(requested.get(0)).endsWith(PluginFixture.MAIN_SOURCES), requested.toString());
        assertTrue(fixture.jarContains(ORDERS_GRAPH));
    }

    /**
     * A build that changes nothing regenerates nothing and recompiles nothing, and the index the previous cycle
     * published is still there afterwards: the completion step writes into the shared work directory, and if
     * that directory were snapshotted as a whole every build would invalidate the one before it.
     */
    @Test
    void noOpBuildDoesNotInvalidateExports() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.run(JAR);
        List<String> published = fixture.localExports();

        BuildResult second = fixture.run(JAR);

        assertEquals(TaskOutcome.UP_TO_DATE, second.task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.UP_TO_DATE, second.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(fixture.exists(MAIN_EXPORTS));
        assertTrue(fixture.inventoryIsSealed(MAIN));
        assertEquals(published, fixture.localExports());
        assertTrue(published.contains("fx.Orders"));
    }

    /**
     * The generator publishes the origin of every declaration relative to the project directory, while the generation
     * fingerprints each original source relative to its own source directory. A machine's source moved unchanged from
     * one populated source directory of the source set to another still regenerates, so the incremental build
     * publishes the origin a clean build publishes, and a build after it changes nothing.
     */
    @Test
    void movingASourceToAnotherSourceDirectoryPublishesItsNewOrigin() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.appendToBuildScript("""
                sourceSets { main { java.srcDir("src/extra/java") } }
                """);
        fixture.writeFile(Path.of("src/extra/java/fx/Extra.java"), """
                package fx;

                /** A plain class that keeps the second source directory populated. */
                final class Extra {

                    private Extra() {
                    }
                }
                """);
        fixture.run(JAR);
        assertEquals("src/main/java/fx/Orders.java", fixture.publishedOrigin(ORDERS));
        Path project = fixture.projectDirectory();
        Files.move(project.resolve("src/main/java/fx/Orders.java"), project.resolve("src/extra/java/fx/Orders.java"));

        BuildResult moved = fixture.run(JAR);
        BuildResult again = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, moved.task(GENERATE.path()).getOutcome());
        assertEquals("src/extra/java/fx/Orders.java", fixture.publishedOrigin(ORDERS));
        assertEquals(TaskOutcome.UP_TO_DATE, again.task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.UP_TO_DATE, again.task(COMPILE_JAVA.path()).getOutcome());
    }

    @Test
    void deletingLastExportPublishesEmptyIndex() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.run(JAR);
        fixture.removeAllStateGraphDeclarations();
        fixture.run(JAR);
        assertTrue(fixture.localExports().isEmpty());
        assertFalse(fixture.jarContains(ORDERS_GRAPH));
        assertFalse(fixture.jarContains(APPROVE_CLASS));
        assertFalse(fixture.jarContains(ORDERS_RUNTIME));
        assertTrue(fixture.jarContains(UNRELATED_CLASS));
    }

    /**
     * Renaming the action a facade binds and the facade itself retires the generated symbol, the generated
     * vocabulary and the companion of the previous names, and leaves nothing of them in the jar.
     */
    @Test
    void renameRetiresNestedSymbolsAndFacades() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.run(JAR);
        assertTrue(fixture.jarContains(APPROVE_CLASS));
        assertTrue(fixture.jarContains(ORDERS_GRAPH));
        assertTrue(fixture.jarContains(ORDERS_RUNTIME));

        fixture.writeSources(renamed());
        fixture.run(JAR);

        assertFalse(fixture.jarContains(APPROVE_CLASS));
        assertFalse(fixture.jarContains(ORDERS_GRAPH));
        assertFalse(fixture.jarContains(ORDERS_RUNTIME));
        assertTrue(fixture.jarContains(new ArchiveEntry("fx/ActionsRefs$Accept.class")));
        assertTrue(fixture.jarContains(new ArchiveEntry("fx/RequestsGraph.class")));
        assertTrue(fixture.jarContains(new ArchiveEntry("fx/RequestsRuntime.class")));
        assertTrue(fixture.jarContains(UNRELATED_CLASS));
        assertEquals(List.of("fx.Requests", "fx.ActionsRefs.Accept", "fx.OrderRefs.Id", "fx.OrderRefs.Status"),
                fixture.localExports());
    }

    /**
     * A compilation javac rejects publishes nothing: the preparation left its pending inventory behind, the
     * completion never ran, and the index of the previous cycle is gone rather than stale.
     */
    @Test
    void failedCompileDoesNotSealInventory() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.run(JAR);
        assertTrue(fixture.inventoryIsSealed(MAIN));

        fixture.writeSources(PluginFixture.brokenDomainSources());
        BuildResult result = fixture.runFailing(JAR);

        assertEquals(TaskOutcome.FAILED, result.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(fixture.exists(Path.of("build/graphmaquina/main/owned-outputs.pending.json")));
        assertFalse(fixture.inventoryIsSealed(MAIN));
        assertFalse(fixture.exists(MAIN_EXPORTS));
    }

    /**
     * The sealed inventory is an output of the compilation, so a build whose inventory is gone compiles again, which
     * seals another, instead of taking the compilation for up to date.
     */
    @Test
    void compilesAgainWhenTheSealedInventoryIsGone() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.run(COMPILE_JAVA);
        assertEquals(TaskOutcome.UP_TO_DATE, fixture.run(COMPILE_JAVA).task(COMPILE_JAVA.path()).getOutcome());
        Files.delete(fixture.projectDirectory().resolve("build/graphmaquina/main/owned-outputs.json"));

        BuildResult result = fixture.run(COMPILE_JAVA);

        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome(), result::getOutput);
        assertTrue(fixture.inventoryIsSealed(MAIN));
    }

    /**
     * Each source set owns its own generation, its own work directory and its own index, so compiling the tests
     * publishes beside the test classes and leaves the index of the main compilation exactly as it was.
     */
    @Test
    void testSourceSetDoesNotOverwriteMainExports() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.run(CLASSES);
        List<String> main = fixture.localExportsOf(MAIN_EXPORTS);

        for (Map.Entry<TypeName, String> source : testDomain().entrySet()) {
            fixture.writeTestSource(source.getKey(), source.getValue());
        }
        BuildResult result = fixture.run(FixtureTask.TEST_CLASSES);

        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_TEST_JAVA.path()).getOutcome());
        assertTrue(fixture.exists(Path.of("build/graphmaquina/test/annotation-manifest.json")));
        assertTrue(fixture.inventoryIsSealed(FixtureSourceSet.TEST));
        assertEquals(List.of("fxt.Tickets", "fxt.TicketActionsRefs.Resolve", "fxt.TicketRefs.Id",
                "fxt.TicketRefs.Status"), fixture.localExportsOf(TEST_EXPORTS));
        assertEquals(main, fixture.localExportsOf(MAIN_EXPORTS));
        assertTrue(main.contains("fx.Orders"));
    }

    /**
     * A source set that declares no StateGraph processor takes no part at all. The wiring is registered on its
     * compilation like on any other and every piece of it is empty: no generation runs for it, no source root
     * is added, no annotation manifest is passed and no lifecycle wraps javac — so its plain JUnit tests
     * compile under {@code -Xlint:all -Werror} without a processor claiming none of their annotations, while
     * the main source set still publishes its own index.
     */
    @Test
    void aSourceSetThatDeclaresNoProcessorIsLeftAlone() throws IOException {
        PluginFixture fixture = PluginFixture.plainJUnitTests(tempDirectory, FIXTURE_REPOSITORY);

        BuildResult result = fixture.run(FixtureTask.BUILD, STACKTRACE);

        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_TEST_JAVA.path()).getOutcome());
        assertNull(result.task(GENERATE_TEST.path()), NO_GENERATION_WIRED);
        assertFalse(fixture.exists(Path.of("build/graphmaquina/test")), "the test source set owns no work directory");
        assertFalse(fixture.exists(Path.of("build/generated/sources/graphmaquina/test")));
        assertFalse(fixture.exists(TEST_EXPORTS));
        List<String> arguments = fixture.testCompilerArguments();
        assertFalse(arguments.stream().anyMatch(argument -> argument.contains("graphmaquina.annotationManifest")),
                arguments.toString());
        assertTrue(arguments.contains("-Werror"), arguments.toString());

        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(fixture.exists(MAIN_EXPORTS));
        assertTrue(fixture.inventoryIsSealed(MAIN));
        assertTrue(fixture.localExportsOf(MAIN_EXPORTS).contains("fx.Orders"));

        // The task is still there to be named, and says which declaration it is waiting for.
        BuildResult asked = fixture.run(GENERATE_TEST, GradleOption.INFO);
        assertEquals(TaskOutcome.SKIPPED, asked.task(GENERATE_TEST.path()).getOutcome());
        assertTrue(asked.getOutput().contains(
                "the test source set declares io.github.graphmaquina:graphmaquina-processor"
                        + " in testAnnotationProcessor"),
                asked::getOutput);
        assertFalse(fixture.exists(Path.of("build/graphmaquina/test")), "a skipped generation writes nothing");
    }

    /**
     * The wiring of a compilation must not depend on when that compilation was realized. A build script that
     * configures {@code compileTestJava} before it declares the processor of the test source set gets the same
     * build as one that does not: the generation runs, the manifest argument reaches javac and the lifecycle
     * seals the inventory, instead of a compilation that was generated for but never prepared.
     */
    @Test
    void wiresACompilationThatWasRealizedBeforeItsDependencies() throws IOException {
        PluginFixture fixture = PluginFixture.realizingCompilationsEarly(tempDirectory, FIXTURE_REPOSITORY);
        for (Map.Entry<TypeName, String> source : testDomain().entrySet()) {
            fixture.writeTestSource(source.getKey(), source.getValue());
        }

        BuildResult result = fixture.run(FixtureTask.TEST_CLASSES, STACKTRACE);

        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE_TEST.path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_TEST_JAVA.path()).getOutcome());
        assertTrue(fixture.exists(Path.of("build/graphmaquina/test/annotation-manifest.json")));
        assertTrue(fixture.inventoryIsSealed(FixtureSourceSet.TEST));
        assertEquals(List.of("fxt.Tickets", "fxt.TicketActionsRefs.Resolve", "fxt.TicketRefs.Id",
                "fxt.TicketRefs.Status"), fixture.localExportsOf(TEST_EXPORTS));
        assertTrue(fixture.inventoryIsSealed(MAIN));
    }

    /**
     * The build is configuration-cache compatible: nothing the plugin puts on a task holds a {@code Project}, a
     * {@code Configuration} or a source set, so the whole cycle stores an entry and the next run reuses it.
     *
     * <p>Gradle keys an entry by the tasks that were requested, so after a {@code clean} run the test asks for
     * {@code jar} twice: the second of them is the one that both reuses the entry and finds every step of the
     * cycle up to date.</p>
     */
    @Test
    void reusesTheConfigurationCache() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        BuildResult clean = fixture.run(FixtureTask.CLEAN, CONFIGURATION_CACHE, STACKTRACE);
        assertTrue(clean.getOutput().contains("Configuration cache entry stored."), clean::getOutput);

        BuildResult first = fixture.run(JAR, CONFIGURATION_CACHE, STACKTRACE);
        BuildResult second = fixture.run(JAR, CONFIGURATION_CACHE, STACKTRACE);

        assertEquals(TaskOutcome.SUCCESS, first.task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, first.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(first.getOutput().contains("Configuration cache entry stored."), first::getOutput);
        assertTrue(second.getOutput().contains("Reusing configuration cache."), second::getOutput);
        assertEquals(TaskOutcome.UP_TO_DATE, second.task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.UP_TO_DATE, second.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(fixture.exists(MAIN_EXPORTS));
        assertTrue(fixture.inventoryIsSealed(MAIN));
        assertTrue(fixture.localExports().contains("fx.Orders"));
    }

    /**
     * A dependency whose only change is the index it publishes still changes what must be generated, which is
     * why the generation task tracks its application classpath as a runtime classpath and not as an ABI.
     */
    @Test
    void resourceOnlyDependencyManifestChangeRegenerates() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.writeDependencyJar(LIBRARY);
        assertEquals(TaskOutcome.SUCCESS, fixture.run(CLASSES).task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.UP_TO_DATE, fixture.run(CLASSES).task(GENERATE.path()).getOutcome());

        fixture.writeDependencyJar(new CompilationId("dep:another-library:main"));

        assertEquals(TaskOutcome.SUCCESS, fixture.run(CLASSES).task(GENERATE.path()).getOutcome());
    }

    /**
     * A dependency published by another tool version is refused, never adapted. The generation fails with
     * {@code SG602} and never falls back to a partial graph: it stops before the preparation retires anything,
     * so the index and the sealed inventory of the previous cycle are exactly what they were.
     */
    @Test
    void refusesAProducerOfAnotherToolVersion() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.run(CLASSES);
        List<String> published = fixture.localExportsOf(MAIN_EXPORTS);

        fixture.writeDependencyJar(LIBRARY, 2, new PluginVersion("0.0.0-other"));
        BuildResult mixed = fixture.runFailing(CLASSES, STACKTRACE);

        assertEquals(TaskOutcome.FAILED, mixed.task(GENERATE.path()).getOutcome());
        assertTrue(mixed.getOutput().contains("[" + DiagnosticCode.SG602 + "]"), mixed::getOutput);
        assertTrue(mixed.getOutput().contains("was written by tool version 0.0.0-other"), mixed::getOutput);

        assertTrue(fixture.inventoryIsSealed(MAIN));
        assertEquals(published, fixture.localExportsOf(MAIN_EXPORTS));
    }

    @Test
    void definitionDefaultHookSurvivesConsumerBuildAndIsRemovedOnEdit() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        Map<TypeName, String> sources = PluginFixture.domainSources();
        sources.put(new TypeName("fx.Persistence"), """
                package fx;

                public final class Persistence {

                    @io.github.graphmaquina.annotation.GraphHook
                    public static void save(Order order) { }
                }
                """);
        String original = sources.get(ORDERS);
        sources.put(ORDERS, original.replace("id = OrderRefs.Id.class)",
                "id = OrderRefs.Id.class, afterCommit = PersistenceRefs.Save.class)"));
        fixture.writeSources(sources);
        fixture.run(JAR, REFRESH_DEPENDENCIES);
        Path runtime = Path.of(fixture.request(MAIN).get(PROCESSOR_SOURCES_OUTPUT.key()).getAsString())
                .resolve("fx/OrdersRuntime.java");
        assertTrue(Files.readString(runtime).contains(".afterCommit(new HookName(\"save\")"));
        assertTrue(fixture.jarContains(new ArchiveEntry("fx/PersistenceRefs$Save.class")));
        sources.put(ORDERS, original);
        fixture.writeSources(sources);
        fixture.run(JAR);
        assertFalse(Files.readString(runtime).contains(".afterCommit("));
    }

    /**
     * The published processor runs inside a real Gradle JavaCompile task and marks the later occurrence of a
     * throwable shared by a recovery rule and the fallback, at the exact source line and caret column in both
     * annotation member orders.
     */
    @Test
    void publishedProcessorLocatesTheLaterDuplicateRecoveryType() throws IOException {
        for (boolean fallbackFirst : List.of(false, true)) {
            Path project = Files.createDirectories(tempDirectory.resolve(
                    fallbackFirst ? "fallback first" : "rules first"));
            PluginFixture fixture = PluginFixture.publishedPlugin(project, FIXTURE_REPOSITORY);
            Map<TypeName, String> sources = PluginFixture.recoverySources();
            String original = sources.get(OrderNames.TICKETS);
            String fallback = "failsOn = InvalidResponseException.class,";
            String source = fallbackFirst
                    ? original.replace("recoveries = {", "failsOn = ServiceUnavailableException.class,\n"
                            + "                        recoveries = {")
                            .replace(fallback, "")
                    : original.replace(fallback, "failsOn = ServiceUnavailableException.class,");
            assertFalse(original.equals(source), "the fallback type must be replaced");
            sources.put(OrderNames.TICKETS, source);
            fixture.writeSources(sources);

            String token = "ServiceUnavailableException.class";
            int occurrence = source.lastIndexOf(token);
            assertTrue(source.indexOf(token) < occurrence, "the type must occur in the rule and fallback");
            int preferred = occurrence + token.lastIndexOf('.');
            int lineNumber = (int) source.substring(0, preferred).chars()
                    .filter((int character) -> character == '\n').count() + 1;
            int columnNumber = preferred - source.lastIndexOf('\n', preferred);
            String sourceLine = source.lines().skip(lineNumber - 1L).findFirst().orElseThrow();

            BuildResult result = fixture.runFailing(COMPILE_JAVA, REFRESH_DEPENDENCIES, STACKTRACE);

            assertEquals(TaskOutcome.FAILED, result.task(COMPILE_JAVA.path()).getOutcome(), result::getOutput);
            String[] lines = result.getOutput().split("\\R");
            int diagnostic = indexOfDiagnostic(lines, lineNumber);
            assertTrue(diagnostic >= 0, result::getOutput);
            assertEquals(sourceLine, lines[diagnostic + 1], result::getOutput);
            assertEquals(" ".repeat(columnNumber - 1) + "^", lines[diagnostic + 2], result::getOutput);
        }
    }

    /**
     * A facade that declares {@code recoveries}, built by the published plugin from the artifacts of this build: the
     * generated vocabulary carries {@code Recovery}, the generated companion one {@code recover} call per rule, and
     * the program the build then runs sees each failure of PUBLISH take the route its kind or its type selects.
     * {@code --refresh-dependencies} is deliberate, for the reason {@link #publishedPluginMarkerResolves()} gives.
     */
    @Test
    void routesTheFailuresOfAFacadeThatDeclaresRecoveries() throws IOException {
        PluginFixture fixture = PluginFixture.publishedPlugin(tempDirectory, FIXTURE_REPOSITORY);
        fixture.writeSources(PluginFixture.recoverySources());
        fixture.appendToBuildScript("""
                tasks.register<JavaExec>("runPublications") {
                    classpath = sourceSets.getByName("main").runtimeClasspath
                    mainClass = "fxr.Publications"
                }
                """);

        BuildResult result = fixture.run(JAR, FixtureTask.RUN_PUBLICATIONS, REFRESH_DEPENDENCIES, STACKTRACE);

        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(FixtureTask.RUN_PUBLICATIONS.path()).getOutcome());
        assertTrue(fixture.jarContains(new ArchiveEntry("fxr/TicketsGraph$Recovery.class")));
        String companion = Files.readString(Path.of(fixture.request(MAIN).get(PROCESSOR_SOURCES_OUTPUT.key())
                .getAsString()).resolve("fxr/TicketsRuntime.java"), StandardCharsets.UTF_8);
        assertTrue(companion.contains(".recover(fxr.PublicationFailures.Unavailable.class,"
                + " TicketChange.SCHEDULE_RETRY, fxr.ServiceUnavailableException.class)"), companion);
        assertTrue(companion.contains(".recover(fxr.PublicationFailures.Rejected.class,"
                + " TicketChange.RECORD_REJECTION, fxr.ProviderRejectedException.class)"), companion);
        assertEquals(List.of(
                "ROUTED UNAVAILABLE SCHEDULE_RETRY RETRY_PENDING kind=Unavailable cause=none",
                "ROUTED REJECTED RECORD_REJECTION REJECTED_BY_PROVIDER kind=Rejected cause=ProviderRejectedException",
                "ROUTED INVALID MARK_INTEGRATION_FAILED INTEGRATION_FAILED kind=none cause=InvalidResponseException"),
                result.getOutput().lines().filter((String line) -> line.startsWith("ROUTED ")).toList(),
                result::getOutput);
    }

    /**
     * A parent that binds one child in two states, through the lookups of an instance host, built by the published
     * plugin from the artifacts of this build: the jar carries the pair vocabulary and the lookup symbols, its index
     * exports those symbols, the parent's companion binds the child's definition twice and the set builds that
     * definition once. The program the build then runs sees each payment start when the booking enters its node, the
     * booking leave each node when its payment is captured, and a payment whose booking is elsewhere refused as
     * detached. {@code --refresh-dependencies} is deliberate, for the reason {@link #publishedPluginMarkerResolves()}
     * gives.
     */
    @Test
    void runsTheSubmachinesOfAParentThatBindsOneChildInTwoStates() throws IOException {
        PluginFixture fixture = PluginFixture.publishedPlugin(tempDirectory, FIXTURE_REPOSITORY);
        fixture.writeSources(PluginFixture.submachineSources());
        fixture.appendToBuildScript("""
                tasks.register<JavaExec>("runBookkeeping") {
                    classpath = sourceSets.getByName("main").runtimeClasspath
                    mainClass = "fxs.Bookkeeping"
                }
                """);

        BuildResult result = fixture.run(JAR, FixtureTask.RUN_BOOKKEEPING, REFRESH_DEPENDENCIES, STACKTRACE);

        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(FixtureTask.RUN_BOOKKEEPING.path()).getOutcome());
        assertTrue(fixture.jarContains(new ArchiveEntry("fxs/BookingsPayments$Submachine.class")));
        assertTrue(fixture.jarContains(new ArchiveEntry("fxs/BookingsPayments$Exit.class")));
        assertTrue(fixture.jarContains(new ArchiveEntry("fxs/LedgerRefs$DepositOf.class")));
        assertEquals(List.of("fxs.Bookings", "fxs.Payments", "fxs.BookingRefs.Balance", "fxs.BookingRefs.Deposit",
                "fxs.BookingRefs.Id", "fxs.BookingRefs.Status", "fxs.LedgerRefs.BalanceOf", "fxs.LedgerRefs.DepositOf",
                "fxs.PaymentRefs.Id", "fxs.PaymentRefs.Status"), fixture.localExports());
        Path generated = Path.of(fixture.request(MAIN).get(PROCESSOR_SOURCES_OUTPUT.key()).getAsString());
        String bookings = Files.readString(generated.resolve("fxs/BookingsRuntime.java"), StandardCharsets.UTF_8);
        assertTrue(bookings.contains("graph(GraphDefinition<Payment, PaymentStatus, PaymentTransition> paymentsGraph,"
                + " Ledger ledger)"), bookings);
        assertTrue(bookings.contains(".submachine(BookingStatus.DEPOSIT, paymentsGraph, (Booking booking) ->"
                + " booking.deposit(), (Payment payment) -> ledger.depositOf(payment))"), bookings);
        assertTrue(bookings.contains(".submachine(BookingStatus.BALANCE, paymentsGraph, (Booking booking) ->"
                + " booking.balance(), (Payment payment) -> ledger.balanceOf(payment))"), bookings);
        String set = Files.readString(generated.resolve("fxs/BillingRuntime.java"), StandardCharsets.UTF_8);
        assertTrue(set.contains("GraphDefinition<Payment, PaymentStatus, PaymentTransition> paymentsGraph"
                + " = PaymentsRuntime.graph();"), set);
        assertTrue(set.contains("StateMachines.from(BookingsRuntime.graph(paymentsGraph, ledger))"), set);
        assertTrue(set.contains("StateMachines.from(paymentsGraph)"), set);
        assertEquals(1, set.split("PaymentsRuntime\\.graph\\(", -1).length - 1, set);
        assertEquals(List.of(
                "BILLING book APPLIED REQUESTED-BOOK->DEPOSIT start DEPOSIT:deposit:PENDING",
                "BILLING deposit APPLIED PENDING-CAPTURE->CAPTURED DEPOSIT-DEPOSIT_PAID->BALANCE"
                        + " start BALANCE:balance:PENDING",
                "BILLING balance APPLIED PENDING-CAPTURE->CAPTURED BALANCE-BALANCE_PAID->CONFIRMED",
                "BILLING early REJECTED DETACHED no parent holds it in DEPOSIT",
                "BILLING states stay=CONFIRMED deposit=CAPTURED balance=CAPTURED unbooked=REQUESTED early=PENDING"),
                result.getOutput().lines().filter((String line) -> line.startsWith("BILLING ")).toList(),
                result::getOutput);
    }

    /**
     * A source set takes part when, and only when, its processor configuration declares the StateGraph
     * processor, so a declaration the build removes again no longer counts: a project that opts out of the
     * processor a shared convention declared for it is left alone, with no generation, no manifest argument
     * for a processor that is not there and no lifecycle around javac.
     */
    @Test
    void aSourceSetWhoseProcessorWasRemovedTakesNoPart() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.removeAllStateGraphDeclarations();
        fixture.appendToBuildScript("""
                configurations.named("annotationProcessor") {
                    dependencies.removeIf {
                        it.group == "io.github.graphmaquina" && it.name == "graphmaquina-processor"
                    }
                }
                """);

        BuildResult result = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        assertNull(result.task(GENERATE.path()), NO_GENERATION_WIRED);
        assertFalse(fixture.exists(Path.of("build/graphmaquina/main")), "the main source set owns no work directory");
        assertTrue(fixture.jarContains(UNRELATED_CLASS));
    }

    /**
     * Whether a source set takes part is settled when the task graph is built, so a processor a
     * {@code withDependencies} action only contributes once the configuration is resolved — while javac's
     * inputs are fingerprinted — cannot switch the compilation's lifecycle on halfway through the build, after
     * the generation was left out of the graph.
     */
    @Test
    void aProcessorAddedWhileResolvingDoesNotChangeParticipationMidBuild() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.removeAllStateGraphDeclarations();
        fixture.replaceInBuildScript("annotationProcessor(\"io.github.graphmaquina:graphmaquina-processor:"
                + PluginFixture.version() + "\")", "");
        fixture.appendToBuildScript("""
                configurations.named("annotationProcessor") {
                    withDependencies {
                        add(project.dependencies.create("io.github.graphmaquina:graphmaquina-processor:%s"))
                    }
                }
                """.formatted(PluginFixture.version()));

        BuildResult result = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        assertNull(result.task(GENERATE.path()), NO_GENERATION_WIRED);
        assertFalse(fixture.exists(Path.of("build/graphmaquina/main")), "no lifecycle step ran for that compilation");
        assertTrue(fixture.jarContains(UNRELATED_CLASS));
    }

    /**
     * A compilation that takes part cannot run its lifecycle without the request its generation writes, and
     * says so instead of handing the generator a file that is not there.
     */
    @Test
    void aCompilationWhoseGenerationDidNotRunSaysSo() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);

        BuildResult result = fixture.runFailing(COMPILE_JAVA, GradleOption.EXCLUDE_TASK, GENERATE);

        assertEquals(TaskOutcome.FAILED, result.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(result.getOutput().contains(
                "does not exist, so 'prepare-compile' cannot run for task ':compileJava'"), result::getOutput);
    }

    /**
     * The identity of a compilation is the group the build script settles on, even when something realizes the
     * generation task before the script sets that group. The same early block reads the source set's
     * directories before the dependencies block declares the processor, which must not settle whether the
     * source set takes part.
     */
    @Test
    void readsTheGroupTheBuildScriptSettlesOn() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.replaceInBuildScript(PluginFixture.GROUP, """
                tasks.withType<GenerateGraphApi> {
                    group = "graphmaquina"
                }
                println("EARLY_MAIN_SOURCE_ROOTS=" + sourceSets.getByName("main").java.srcDirs.size)

                group = "fx.build"
                """);

        BuildResult result = fixture.run(JAR);

        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.path()).getOutcome());
        assertEquals("fx.build:fixture:main",
                fixture.request(MAIN).get(RequestField.COMPILATION_ID.key()).getAsString());
        assertTrue(fixture.jarContains(ORDERS_GRAPH));
    }

    /**
     * A generator that completes may still have written something on its error stream — a JVM warning, or a
     * warning of its own — and the build log is the only place that reaches anyone.
     */
    @Test
    void logsWhatACompletedGeneratorReportedOnItsErrorStream() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.replaceGeneratorWithOneThatReports("GENERATOR-STDERR-PROBE");

        BuildResult result = fixture.run(GENERATE);

        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.path()).getOutcome());
        assertTrue(result.getOutput().contains(
                "the StateGraph generator reported while running 'generate': GENERATOR-STDERR-PROBE"),
                result::getOutput);
    }

    /**
     * The compilation carrier is tool-internal: the completion keeps its class out of the jar, and the plugin
     * keeps its source out of the sources jar and the API documentation of the source set as well, so a
     * published project never shows it, whatever the package the generator emits it into.
     */
    @Test
    void keepsTheCarrierOutOfThePublishedSourcesAndDocumentation() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.appendToBuildScript("""
                java {
                    withSourcesJar()
                    withJavadocJar()
                }
                """);

        BuildResult result = fixture.run(JAR, FixtureTask.SOURCES_JAR, FixtureTask.JAVADOC_JAR);

        assertEquals(TaskOutcome.SUCCESS, result.task(FixtureTask.JAVADOC.path()).getOutcome());
        List<String> sources = fixture.archiveEntries(Path.of("build/libs/fixture-1.0.0-sources.jar"));
        List<String> documentation = fixture.archiveEntries(Path.of("build/libs/fixture-1.0.0-javadoc.jar"));
        assertTrue(sources.contains("fx/OrdersGraph.java"), sources::toString);
        assertTrue(documentation.contains("fx/OrdersGraph.html"), documentation::toString);
        for (String carrier : fixture.carrierNames()) {
            assertFalse(sources.stream().anyMatch((String entry) ->
                    entry.endsWith("/" + carrier + TypeName.SOURCE_EXTENSION)), sources::toString);
            assertFalse(documentation.stream().anyMatch((String entry) -> entry.endsWith("/" + carrier + ".html")),
                    documentation::toString);
        }
        assertFalse(sources.stream().anyMatch((String entry) -> entry.startsWith(CARRIER_PACKAGE)),
                sources::toString);
        assertFalse(documentation.stream().anyMatch((String entry) -> entry.startsWith(CARRIER_PACKAGE)),
                documentation::toString);
        assertFalse(fixture.jarContainsGraphCompilationCarrier());
    }

    /**
     * A dependency on files has no group, so it is no coordinates the plugin could take for the StateGraph processor:
     * a source set that declares nothing else takes no part, and the one that declares the processor too still does.
     */
    @Test
    void readsPastAnAnnotationProcessorDeclaredAsAFile() throws IOException {
        PluginFixture fixture = PluginFixture.basic(tempDirectory, FIXTURE_REPOSITORY);
        fixture.appendToBuildScript("""
                sourceSets.create("tools")
                dependencies {
                    annotationProcessor(files("lib/absent.jar"))
                    "toolsAnnotationProcessor"(files("lib/absent.jar"))
                }
                """);
        fixture.writeFile(Path.of("src/tools/java/fx/tools/Tool.java"), """
                package fx.tools;

                /** A class of a source set without graphs. */
                public final class Tool {
                }
                """);

        BuildResult result = fixture.run(JAR, FixtureTask.TOOLS_CLASSES);

        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.path()).getOutcome());
        assertNull(result.task(FixtureTask.GENERATE_TOOLS.path()), result::getOutput);
        assertEquals(TaskOutcome.SUCCESS, result.task(FixtureTask.COMPILE_TOOLS_JAVA.path()).getOutcome());
        assertTrue(fixture.jarContains(ORDERS_GRAPH));
    }

    /** The index of the first line that reports {@code SG304} at {@code lineNumber} of {@code Tickets.java}, or -1. */
    private static int indexOfDiagnostic(String[] lines, int lineNumber) {
        for (int index = 0; index < lines.length; index++) {
            if (lines[index].contains("Tickets.java:" + lineNumber + ": error: [" + DiagnosticCode.SG304 + "]")) {
                return index;
            }
        }
        return -1;
    }

    /** The domain with the action and the facade renamed, so the previous names must be retired. */
    private static Map<TypeName, String> renamed() {
        Map<TypeName, String> sources = PluginFixture.domainSources();
        sources.remove(ORDERS);
        sources.put(OrderNames.ACTIONS, """
                package fx;

                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;

                /** The action host of the graph, with its action renamed. */
                public final class Actions {

                    @GraphAction
                    public ActionOutcome accept(TransitionContext<Order, Status, Transition> context) {
                        return ActionOutcome.ok();
                    }
                }
                """);
        TypeName requests = new TypeName("fx.Requests");
        sources.put(requests, PluginFixture.orders(requests, BoundAction.ACCEPT));
        return sources;
    }
}
