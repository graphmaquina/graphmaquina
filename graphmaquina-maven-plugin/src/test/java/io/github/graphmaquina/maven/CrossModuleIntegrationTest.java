package io.github.graphmaquina.maven;

import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.maven.Coordinates.GroupId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static io.github.graphmaquina.maven.MavenFixture.EXPORTS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The two reference scenarios of composing machines across modules, built by a real {@code mvn} and run: a booking
 * whose deposit, a payment of the producer, is captured leaves for {@code CONFIRMED}, and a paid order ships once the
 * last of its items, items of the producer, is packed. The consumer receives the producer once as the jar the
 * producer's own build installed, and once as a module of the same reactor; an installed jar stripped of its export
 * index is refused, naming the jar. A machine may also name reasons that another module declares.
 */
class CrossModuleIntegrationTest {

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

    /** The program of the consumer of the producer and of the desk of the loans. */
    private static final ClassName SCENARIO = new ClassName("app.Scenario");

    /** The packages of the producer, which no source of the consumer of its installed jar may lie in. */
    private static final List<String> PRODUCER_PACKAGES = List.of("pay", "stock");

    /** The file repository the Gradle build published every StateGraph artifact of this version to. */
    private final Path fixtureRepository = BuildProperty.FIXTURE_REPOSITORY.path();

    @TempDir
    Path tempDirectory;

    /**
     * The consumer, the {@code it/consumer} project, holds only its own sources and depends on the jar the producer's
     * build installed; the line it prints, over that jar and nothing else of the producer, is the one both scenarios
     * report.
     */
    @Test
    void anInstalledProducerAndAnIndependentConsumerRunBothScenarios() throws IOException {
        installProducer();
        MavenFixture consumer = MavenFixture.consumer(tempDirectory, fixtureRepository);
        consumer.writeSources(MavenFixture.crossModuleSources(CrossModuleProject.CONSUMER));

        MavenResult result = consumer.run(MavenPhase.PACKAGE);

        assertEquals(0, result.exitCode(), result.output());
        assertEquals(List.of(), producerSourcesIn(consumer.projectDirectory()));
        String printed = consumer.runMain(SCENARIO, List.of(installedProducer()));
        assertTrue(printsBothScenarios(printed), printed);
    }

    /**
     * The parent builds the modules {@code producer} and {@code consumer} in one reactor, the consumer depending on
     * {@code fx.build:producer:1.0.0}, which the reactor resolves to the module it just built, never to an installed
     * artifact; the line the consumer prints over the producer's classes is the one both scenarios report.
     */
    @Test
    void aReactorBuildRunsBothScenarios() throws IOException {
        MavenFixture parent = MavenFixture.project(tempDirectory, fixtureRepository, Map.of());
        MavenFixture consumer = parent.reactor();

        MavenResult result = parent.run(MavenPhase.PACKAGE);

        assertEquals(0, result.exitCode(), result.output());
        String printed = consumer.runMain(SCENARIO,
                List.of(parent.projectDirectory().resolve("producer/target/classes")));
        assertTrue(printsBothScenarios(printed), printed);
    }

    /**
     * {@code refusals} declares the reasons of the loans, an enum and the record of a detail, in a module that inherits
     * nothing of StateGraph; {@code loans} declares the machine that names them, and {@code desk} runs it and reads
     * each refusal by those types, over the jars of the other two. The generation of the loans finds the enum in the
     * jar of {@code refusals} and nowhere else of that module.
     */
    @Test
    void aMachineTakesItsReasonsFromAnotherJar() throws IOException {
        MavenFixture parent = MavenFixture.project(tempDirectory, fixtureRepository, Map.of());
        MavenFixture desk = parent.reasonsReactor();

        MavenResult result = parent.run(MavenPhase.PACKAGE);

        assertEquals(0, result.exitCode(), result.output());
        Path refusals = parent.jarOf(FixtureProject.REFUSALS);
        assertEquals(REFUSALS_READ, desk.runMain(SCENARIO, List.of(refusals, parent.jarOf(FixtureProject.LOANS)))
                .lines().toList());
        Path build = parent.projectDirectory().toRealPath();
        assertEquals(List.of(refusals.toRealPath()), parent.generationClasspathOf(FixtureProject.LOANS).stream()
                .filter((Path entry) -> entry.startsWith(build)).toList());
    }

    /**
     * The installed jar without its export index still holds the class files of the payments and the items, which
     * javac would read; the consumer's generation refuses the machines it cannot trust, naming the jar of the local
     * repository they come from. The installed jar is put back as the producer's build installed it however the build
     * ends, since every fixture build of this module shares that repository.
     */
    @Test
    void anInstalledProducerWithoutItsIndexIsRefusedNamingTheJar() throws IOException {
        installProducer();
        Path installed = installedProducer();
        byte[] original = Files.readAllBytes(installed);
        MavenResult result;
        try {
            Files.write(installed, withoutIndex(installed));
            MavenFixture consumer = MavenFixture.consumer(tempDirectory, fixtureRepository);
            consumer.writeSources(MavenFixture.crossModuleSources(CrossModuleProject.CONSUMER));
            result = consumer.run(MavenPhase.PACKAGE);
        } finally {
            Files.write(installed, original);
        }

        assertNotEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("[" + DiagnosticCode.SG602 + "]"), result.output());
        assertTrue(result.output().contains(installed + ", which carries no export index"), result.output());
    }

    /**
     * {@code list-exports} reads the dependencies without generating: an installed producer whose index another tool
     * version wrote, which the consumer's generation refuses with {@code SG602}, is listed with that refusal, and the
     * goal succeeds. The installed jar is put back as the producer's build installed it however the build ends.
     */
    @Test
    void anInstalledProducerOfAnotherToolVersionIsListedAsRefused() throws IOException {
        installProducer();
        Path installed = installedProducer();
        byte[] original = Files.readAllBytes(installed);
        MavenResult result;
        try {
            Files.write(installed, withToolVersion(installed, "0.0.1"));
            MavenFixture consumer = MavenFixture.consumer(tempDirectory, fixtureRepository);
            consumer.writeSources(MavenFixture.crossModuleSources(CrossModuleProject.CONSUMER));
            result = consumer.run(StateGraphGoal.LIST_EXPORTS.byPrefix());
        } finally {
            Files.write(installed, original);
        }

        assertEquals(0, result.exitCode(), result.output());
        assertTrue(result.output().contains("graphmaquina export index: " + installed), result.output());
        assertTrue(result.output().contains("  refused by " + DiagnosticCode.SG602.name()
                + ": written by tool version 0.0.1; this tool is "), result.output());
    }

    /**
     * Installs the producer, {@code fx.build:fixture:1.0.0}, into the fixtures' local repository with its own build,
     * which publishes the export index inside its jar.
     */
    private void installProducer() throws IOException {
        MavenFixture producer = MavenFixture.project(tempDirectory, fixtureRepository,
                MavenFixture.crossModuleSources(CrossModuleProject.PRODUCER));
        MavenResult result = producer.run(MavenPhase.INSTALL);
        assertEquals(0, result.exitCode(), result.output());
        assertTrue(producer.jarContains(EXPORTS));
    }

    /** The jar {@link #installProducer} installed. */
    private static Path installedProducer() {
        return MavenFixture.installedJar(new Coordinates(new GroupId("fx.build"), FixtureProject.BASIC.artifactId()),
                "1.0.0");
    }

    /** Whether {@code output} holds the line of both scenarios, as a whole line. */
    private static boolean printsBothScenarios(String output) {
        return output.lines().anyMatch((String line) -> line.equals(BOTH_SCENARIOS));
    }

    /**
     * The Java sources anywhere under {@code project}, its own and the generated ones alike, whose directory is named
     * after a package of the producer.
     */
    private static List<Path> producerSourcesIn(Path project) throws IOException {
        try (Stream<Path> walk = Files.walk(project)) {
            return walk.filter((Path file) -> file.toString().endsWith(MavenFixture.SOURCE_SUFFIX))
                    .filter((Path file) -> PRODUCER_PACKAGES.contains(file.getParent().getFileName().toString()))
                    .toList();
        }
    }

    /** The entries of {@code jar}, in its order, with its export index's tool version replaced by {@code version}. */
    private static byte[] withToolVersion(Path jar, String version) throws IOException {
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
                    out.write(EXPORTS.value().equals(entry.getName())
                            ? versioned.getBytes(StandardCharsets.UTF_8) : read);
                }
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    /** The entries of {@code jar}, in its order, all but the export index. */
    private static byte[] withoutIndex(Path jar) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipFile source = new ZipFile(jar.toFile(), StandardCharsets.UTF_8);
                ZipOutputStream out = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (ZipEntry entry : source.stream()
                    .filter((ZipEntry kept) -> !EXPORTS.value().equals(kept.getName())).toList()) {
                out.putNextEntry(new ZipEntry(entry.getName()));
                try (InputStream content = source.getInputStream(entry)) {
                    content.transferTo(out);
                }
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
}
