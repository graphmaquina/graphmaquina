package io.github.graphmaquina.gradle;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static io.github.graphmaquina.gradle.CrossModuleProject.CONSUMER;
import static io.github.graphmaquina.gradle.CrossModuleProject.DESK;
import static io.github.graphmaquina.gradle.CrossModuleProject.FIXED;
import static io.github.graphmaquina.gradle.CrossModuleProject.LOANS;
import static io.github.graphmaquina.gradle.CrossModuleProject.PRODUCER;
import static io.github.graphmaquina.gradle.CrossModuleProject.REFUSALS;
import static io.github.graphmaquina.gradle.CrossModuleProject.UNUSED;
import static io.github.graphmaquina.gradle.FixtureTask.COMPILE_JAVA;
import static io.github.graphmaquina.gradle.FixtureTask.EXPORT_DOT;
import static io.github.graphmaquina.gradle.FixtureTask.GENERATE;
import static io.github.graphmaquina.gradle.FixtureTask.LIST_EXPORTS;
import static io.github.graphmaquina.gradle.FixtureTask.RUN_SCENARIO;
import static io.github.graphmaquina.gradle.GradleOption.REFRESH_DEPENDENCIES;
import static io.github.graphmaquina.gradle.GradleOption.STACKTRACE;
import static io.github.graphmaquina.gradle.PluginFixture.BUILD_SCRIPT;
import static io.github.graphmaquina.gradle.PluginFixture.EXPORTS;
import static io.github.graphmaquina.gradle.PluginFixture.FIXTURE_REPOSITORY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The two reference scenarios of composing machines across modules, built and run through the plugin: a booking whose
 * deposit, a payment of the producer, is captured leaves for {@code CONFIRMED}, and a paid order ships once the last
 * of its items, items of the producer, is packed. The consumer receives the producer once as the jar a real build of
 * the producer assembled, and once as a project of the same multi-project build; a jar stripped of its export index is
 * refused, naming the jar, and a library producer that keeps the module of its enums off its consumers' compile
 * classpath is reported as missing them. A machine may also name reasons that another module declares.
 */
class CrossModuleFunctionalTest {

    /**
     * What {@code app.Scenario} prints: the booking and its deposit once the deposit is captured, then the order after
     * its first item is packed and after its last.
     */
    private static final String BOTH_SCENARIOS = "CONFIRMED CAPTURED / PAID SHIPPED";

    /**
     * What the program of the loans prints, one line for each refusal: the kind, the constant, the day the detail
     * carries and the words. The refusals are those of a guard, of a {@code Reject}, of a policy and of the terminal
     * state, which has no constant.
     */
    private static final List<String> REFUSALS_READ = List.of(
            "refused: GUARD Optional[ON_LOAN] Optional[2027-01-09] the copy is on loan until 2027-01-09",
            "refused: NO_TRANSITION Optional[NOTHING_LENT] Optional.empty nothing was lent yet",
            "refused: NO_TRANSITION Optional[ALREADY_LENT] Optional.empty the copy is already lent",
            "refused: NO_TRANSITION Optional.empty Optional.empty terminal state RETURNED accepts no transitions");

    /** The packages of the producer, which no source root of the consumer of its jar may hold. */
    private static final List<String> PRODUCER_PACKAGES = List.of("pay", "stock");

    /**
     * The enums of the payments, which {@link #splitDomain} moves out of the producer into {@code domain}, each at
     * the same place in both.
     */
    private static final List<Path> PAYMENT_ENUMS = List.of(Path.of("src/main/java/pay/PaymentStatus.java"),
            Path.of("src/main/java/pay/PaymentTransition.java"));

    /** The build script of {@code domain}: a library of plain enums, compiled as every fixture compiles. */
    private static final String DOMAIN_BUILD = """
            plugins {
                `java-library`
            }

            java {
                toolchain { languageVersion = JavaLanguageVersion.of(21) }
            }

            tasks.withType<JavaCompile>().configureEach {
                options.encoding = "UTF-8"
                options.release = 21
            }
            """;

    /** What a build script of {@link #splitDomain} appends to depend on {@code domain}. */
    private static final String DEPENDS_ON_DOMAIN = """

            dependencies {
                implementation(project(":domain"))
            }
            """;

    /** The one class of {@code unused} and of {@code fixed}, which uses nothing of the producer. */
    private static final String NOTE = """
            package other;

            /** A class that uses nothing of the producer. */
            public final class Note {
            }
            """;

    /** Where a project keeps {@link #NOTE}. */
    private static final Path NOTE_SOURCE = Path.of("src/main/java/other/Note.java");

    @TempDir
    Path tempDirectory;

    /**
     * The consumer holds only its own sources and the jar the producer's build assembled; the line it prints is the
     * one both scenarios report.
     */
    @Test
    void aConsumerOfAProducerJarRunsBothScenarios() throws IOException {
        PluginFixture consumer = consumerOf(Files.readAllBytes(builtProducerJar()));
        consumer.addRunScenario();

        BuildResult result = consumer.run(RUN_SCENARIO, STACKTRACE);

        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.path()).getOutcome());
        assertTrue(printsBothScenarios(result), result::getOutput);
        assertEquals(List.of(), producerPackagesIn(consumer.mainSourceRoots()));
    }

    /**
     * {@code consumer} depends on {@code producer} with {@code project(":producer")}, and both resolve the plugin
     * by its version from the fixture repository, as a build outside this repository does.
     * {@code --refresh-dependencies} is deliberate: the plugin is republished under the same version before every
     * run.
     */
    @Test
    void aMultiProjectBuildRunsBothScenarios() throws IOException {
        PluginFixture build = PluginFixture.multiProject(tempDirectory, FIXTURE_REPOSITORY);

        BuildResult result = build.run(RUN_SCENARIO.in(CONSUMER), REFRESH_DEPENDENCIES, STACKTRACE);

        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.in(PRODUCER).path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(FixtureTask.JAR.in(PRODUCER).path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.in(CONSUMER).path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.in(CONSUMER).path()).getOutcome());
        assertTrue(printsBothScenarios(result), result::getOutput);
    }

    /**
     * The consumer's booking binds the producer's payment machine as a sub-machine: its exported diagram draws that
     * child as a cluster, from the {@code structure()} of the producer's companion, and the producer exports its own.
     */
    @Test
    void theConsumersExportDrawsTheChildOfTheProducer() throws IOException {
        PluginFixture build = PluginFixture.multiProject(tempDirectory, FIXTURE_REPOSITORY);

        BuildResult result = build.run(EXPORT_DOT.in(CONSUMER), EXPORT_DOT.in(PRODUCER), REFRESH_DEPENDENCIES,
                STACKTRACE);

        assertEquals(TaskOutcome.SUCCESS, result.task(EXPORT_DOT.in(CONSUMER).path()).getOutcome());
        Path diagram = build.projectDirectory().resolve("consumer/build/graphmaquina/main/dot/book.Bookings.dot");
        String bookings = Files.readString(diagram, StandardCharsets.UTF_8);
        assertTrue(bookings.contains("subgraph cluster"), bookings);
        assertTrue(bookings.contains(": Payment/PaymentStatus</font>>;"), bookings);
        assertTrue(Files.isRegularFile(
                build.projectDirectory().resolve("producer/build/graphmaquina/main/dot/pay.Payments.dot")));
    }

    /**
     * {@code listStateGraphExports} prints the export index of each entry of the consumer's compile classpath that
     * publishes one: the producer's, with the tool version that wrote it and its machines, and no refusal.
     */
    @Test
    void theConsumerListsTheExportIndexOfItsProducer() throws IOException {
        PluginFixture build = PluginFixture.multiProject(tempDirectory, FIXTURE_REPOSITORY);

        BuildResult result = build.run(LIST_EXPORTS.in(CONSUMER), REFRESH_DEPENDENCIES, STACKTRACE);

        assertEquals(TaskOutcome.SUCCESS, result.task(LIST_EXPORTS.in(CONSUMER).path()).getOutcome());
        assertTrue(result.getOutput().contains("graphmaquina export index: "), result::getOutput);
        assertTrue(result.getOutput().contains("  machines: ") && result.getOutput().contains("pay.Payments"),
                result::getOutput);
        assertTrue(!result.getOutput().contains("  refused by " + DiagnosticCode.SG602.name()), result::getOutput);
        assertTrue(build.exists(Path.of("consumer/build/graphmaquina/main/list-exports-request.json")),
                result::getOutput);
    }

    /**
     * The same build with a producer that applies {@code java-library}, as a library module does: the consumer then
     * compiles against the producer's directory of classes, where the producer's compilation published its export
     * index, instead of against its jar. The consumer's generation request lists that directory and nothing else of
     * the producer, by the real path Gradle reads the build at.
     */
    @Test
    void aMultiProjectBuildWithALibraryProducerRunsBothScenarios() throws IOException {
        PluginFixture build = PluginFixture.multiProjectWithLibraryProducer(tempDirectory, FIXTURE_REPOSITORY);

        BuildResult result = build.run(RUN_SCENARIO.in(CONSUMER), REFRESH_DEPENDENCIES, STACKTRACE);

        Path producer = build.projectDirectory().resolve(PRODUCER.directory()).toRealPath();
        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.in(PRODUCER).path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.in(CONSUMER).path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.in(CONSUMER).path()).getOutcome());
        assertTrue(printsBothScenarios(result), result::getOutput);
        assertEquals(List.of(producer.resolve("build/classes/java/main").toString()),
                classpathUnder(build, CONSUMER, producer));
    }

    /**
     * {@code refusals} declares the reasons of the loans, an enum and the record of a detail, without the plugin and
     * without the processor; {@code loans} declares the machine that names them, and {@code desk} runs it and reads
     * each refusal by those types. The generation of the loans finds the enum in the jar of {@code refusals} and
     * nowhere else of that project.
     */
    @Test
    void aMachineTakesItsReasonsFromAnotherJar() throws IOException {
        PluginFixture build = PluginFixture.reasonsOfAnotherModule(tempDirectory, FIXTURE_REPOSITORY);

        BuildResult result = build.run(RUN_SCENARIO.in(DESK), REFRESH_DEPENDENCIES, STACKTRACE);

        Path refusals = build.projectDirectory().resolve(REFUSALS.directory()).toRealPath();
        assertEquals(null, result.task(GENERATE.in(REFUSALS).path()), result::getOutput);
        assertEquals(TaskOutcome.SUCCESS, result.task(GENERATE.in(LOANS).path()).getOutcome());
        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.in(LOANS).path()).getOutcome());
        assertEquals(REFUSALS_READ, result.getOutput().lines()
                .filter((String line) -> line.startsWith("refused: ")).toList(), result::getOutput);
        assertEquals(List.of(refusals.resolve("build/libs/refusals-1.0.0.jar").toString()),
                classpathUnder(build, LOANS, refusals));
    }

    /**
     * A producer that applies {@code java-library} and declares the module of the payments' enums, {@code domain}, with
     * {@code implementation}, which leaves that module off the compile classpath of its consumers, the classpath the
     * plugin hands the generator and javac. {@code unused}, which uses no machine of the producer, is refused by the
     * processor, which checks the export index of every dependency, as missing the state enum; {@code consumer},
     * whose bookings declare the payments a peer, is refused by the generator the same way, naming the producer's
     * directory of classes. {@code fixed}, the same as {@code unused} with {@code domain} as a dependency of its own,
     * compiles.
     */
    @Test
    void aLibraryProducerThatKeepsItsEnumsFromItsConsumersIsReportedAsMissingThem() throws IOException {
        PluginFixture build = PluginFixture.multiProjectWithLibraryProducer(tempDirectory, FIXTURE_REPOSITORY);
        splitDomain(build);

        BuildResult result = build.runFailing(COMPILE_JAVA.in(UNUSED), COMPILE_JAVA.in(CONSUMER),
                COMPILE_JAVA.in(FIXED), GradleOption.CONTINUE, REFRESH_DEPENDENCIES, STACKTRACE);

        Path classes = build.projectDirectory().resolve(PRODUCER.directory()).toRealPath()
                .resolve("build/classes/java/main");
        assertEquals(TaskOutcome.SUCCESS, result.task(COMPILE_JAVA.in(FIXED).path()).getOutcome());
        assertEquals(TaskOutcome.FAILED, result.task(COMPILE_JAVA.in(UNUSED).path()).getOutcome());
        assertTrue(result.getOutput().contains("[" + DiagnosticCode.SG602 + "] the annotation manifest "),
                result::getOutput);
        assertTrue(result.getOutput().contains(" describes the machine pay.Payments over the state enum"
                + " pay.PaymentStatus, which that machine passes to Machine but this compilation's classpath does not"
                + " declare: add the dependency that declares that type to this compilation's classpath"),
                result::getOutput);
        assertEquals(TaskOutcome.FAILED, result.task(GENERATE.in(CONSUMER).path()).getOutcome());
        assertTrue(result.getOutput().contains("[" + DiagnosticCode.SG602 + "] the peer machine pay.Payments declared"
                + " by book.Bookings comes from " + classes + ", but the state type pay.PaymentStatus that it passes"
                + " to Machine is missing from this classpath"), result::getOutput);
    }

    /**
     * The producer's jar without its export index still holds the class files of the payments and the items, which
     * javac would read; the generation refuses the machines it cannot trust, naming the jar they come from by its
     * real path, the one Gradle reads the project at, under a directory whose name is not plain ASCII.
     */
    @Test
    void aProducerJarWithoutItsIndexIsRefusedNamingTheJar() throws IOException {
        PluginFixture consumer = consumerOf(withoutIndex(builtProducerJar()));

        BuildResult result = consumer.runFailing(FixtureTask.CLASSES, STACKTRACE);

        assertEquals(TaskOutcome.FAILED, result.task(GENERATE.path()).getOutcome());
        assertTrue(result.getOutput().contains("[" + DiagnosticCode.SG602 + "]"), result::getOutput);
        Path producerJar = consumer.projectDirectory().resolve(PluginFixture.PRODUCER_JAR).toRealPath();
        assertTrue(result.getOutput().contains(producerJar + ", which carries no export index"), result::getOutput);
    }

    /**
     * The listing reads the classpath without generating: a producer jar whose index another tool version wrote,
     * which the consumer's generation refuses with {@code SG602}, is listed with that refusal, and the generation does
     * not run.
     */
    @Test
    void anIndexOfAnotherToolVersionIsListedAsRefusedWithoutGenerating() throws IOException {
        PluginFixture consumer = consumerOf(withToolVersion(builtProducerJar(), new PluginVersion("0.0.1")));

        BuildResult result = consumer.run(LIST_EXPORTS, STACKTRACE);

        assertEquals(TaskOutcome.SUCCESS, result.task(LIST_EXPORTS.path()).getOutcome());
        assertEquals(null, result.task(GENERATE.path()), result::getOutput);
        assertTrue(result.getOutput().contains("  refused by " + DiagnosticCode.SG602.name()
                + ": written by tool version 0.0.1; this tool is "), result::getOutput);
    }

    /** Builds the producer's jar with its own build, which publishes the export index inside it. */
    private Path builtProducerJar() throws IOException {
        Path directory = Files.createDirectories(tempDirectory.resolve(PRODUCER.directory()));
        PluginFixture producer = PluginFixture.project(directory, FIXTURE_REPOSITORY,
                PluginFixture.crossModuleSources(PRODUCER));
        producer.run(FixtureTask.JAR, STACKTRACE);
        assertTrue(producer.jarContains(EXPORTS));
        return producer.jar();
    }

    /**
     * The consumer's own sources, with {@code producerJar} as {@link PluginFixture#PRODUCER_JAR}, under another group
     * than the producer's, so the two compilations keep two identities.
     */
    private PluginFixture consumerOf(byte[] producerJar) throws IOException {
        Path directory = Files.createDirectories(tempDirectory.resolve(CONSUMER.directory()));
        PluginFixture consumer = PluginFixture.project(directory, FIXTURE_REPOSITORY,
                PluginFixture.crossModuleSources(CONSUMER));
        consumer.moveToTheGroupOfAConsumer();
        consumer.writeFile(PluginFixture.PRODUCER_JAR, producerJar);
        return consumer;
    }

    /**
     * Rewrites the build {@link PluginFixture#multiProjectWithLibraryProducer} wrote: the payments' enums move into the
     * new library {@code domain}, which the producer declares with {@code implementation}, and two more consumers of
     * the producer, {@code unused} and {@code fixed}, each with the consumer's build script and one class that uses
     * nothing of the producer; {@code fixed} also depends on {@code domain}.
     */
    private static void splitDomain(PluginFixture build) throws IOException {
        Path root = build.projectDirectory();
        Path settings = root.resolve(PluginFixture.SETTINGS_SCRIPT);
        String included = "include(\"producer\", \"consumer\")";
        String content = Files.readString(settings, StandardCharsets.UTF_8);
        assertTrue(content.contains(included), content);
        Files.writeString(settings, content.replace(included,
                "include(\"producer\", \"consumer\", \"domain\", \"unused\", \"fixed\")"), StandardCharsets.UTF_8);
        build.writeFile(CrossModuleProject.DOMAIN.file(BUILD_SCRIPT), DOMAIN_BUILD);
        for (Path source : PAYMENT_ENUMS) {
            Path target = root.resolve(CrossModuleProject.DOMAIN.file(source));
            Files.createDirectories(target.getParent());
            Files.move(root.resolve(PRODUCER.file(source)), target);
        }
        Files.writeString(root.resolve(PRODUCER.file(BUILD_SCRIPT)), DEPENDS_ON_DOMAIN, StandardCharsets.UTF_8,
                StandardOpenOption.APPEND);
        String consumer = Files.readString(root.resolve(CONSUMER.file(BUILD_SCRIPT)), StandardCharsets.UTF_8);
        build.writeFile(UNUSED.file(BUILD_SCRIPT), consumer);
        build.writeFile(UNUSED.file(NOTE_SOURCE), NOTE);
        build.writeFile(FIXED.file(BUILD_SCRIPT), consumer + DEPENDS_ON_DOMAIN);
        build.writeFile(FIXED.file(NOTE_SOURCE), NOTE);
    }

    /**
     * The entries of the classpath the generation request of {@code project} lists that lie under {@code root}, in
     * the request's order.
     */
    private static List<String> classpathUnder(PluginFixture build, CrossModuleProject project, Path root)
            throws IOException {
        Path request = build.projectDirectory().resolve(
                project.file(FixtureSourceSet.MAIN.workDirectory().resolve(PluginFixture.REQUEST_FILE)));
        JsonObject parsed = JsonParser.parseString(Files.readString(request, StandardCharsets.UTF_8))
                .getAsJsonObject();
        return parsed.getAsJsonArray(RequestField.CLASSPATH.key()).asList().stream()
                .map(JsonElement::getAsString)
                .filter((String entry) -> Path.of(entry).startsWith(root))
                .toList();
    }

    /** Whether the build printed the line of both scenarios, as a whole line. */
    private static boolean printsBothScenarios(BuildResult result) {
        return result.getOutput().lines().anyMatch((String line) -> line.equals(BOTH_SCENARIOS));
    }

    /** The directories of the producer's packages that any of {@code roots} holds. */
    private static List<Path> producerPackagesIn(List<String> roots) {
        return roots.stream()
                .flatMap((String root) -> PRODUCER_PACKAGES.stream().map((String name) -> Path.of(root, name)))
                .filter((Path directory) -> Files.exists(directory))
                .toList();
    }

    /** The bytes of {@code jar} with the tool version of its export index replaced by {@code version}. */
    private static byte[] withToolVersion(Path jar, PluginVersion version) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipFile source = new ZipFile(jar.toFile(), StandardCharsets.UTF_8);
                ZipOutputStream out = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (ZipEntry entry : source.stream().toList()) {
                out.putNextEntry(new ZipEntry(entry.getName()));
                try (InputStream content = source.getInputStream(entry)) {
                    byte[] read = content.readAllBytes();
                    String index = new String(read, StandardCharsets.UTF_8);
                    String versioned = index.replaceFirst("\"toolVersion\"\\s*:\\s*\"[^\"]*\"",
                            "\"toolVersion\": \"" + version + "\"");
                    out.write(isIndex(entry) ? versioned.getBytes(StandardCharsets.UTF_8) : read);
                }
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    /** The bytes of {@code jar} without its export index, the other entries in their order. */
    private static byte[] withoutIndex(Path jar) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipFile source = new ZipFile(jar.toFile(), StandardCharsets.UTF_8);
                ZipOutputStream out = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (ZipEntry entry : source.stream().filter((ZipEntry kept) -> !isIndex(kept)).toList()) {
                out.putNextEntry(new ZipEntry(entry.getName()));
                try (InputStream content = source.getInputStream(entry)) {
                    content.transferTo(out);
                }
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static boolean isIndex(ZipEntry entry) {
        return EXPORTS.name().equals(entry.getName());
    }
}
