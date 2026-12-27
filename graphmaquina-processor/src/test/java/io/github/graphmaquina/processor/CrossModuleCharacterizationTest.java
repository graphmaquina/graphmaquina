package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * How a consumer that takes machines from a dependency jar is treated today, pinned as it is so that a change to it
 * is a decision a test shows.
 *
 * <p>The producer is the machine {@code pay.Payments}. A consumer reaches it in two ways: {@code book.Bookings}
 * declares it a peer with {@code @GraphPeers} and binds it as the sub-machine of its state {@code DEPOSIT}, in the set
 * {@code book.Shop}, and {@code cons.Shelf} holds it in a set. The generator reads and checks the indexes the
 * dependencies published before it resolves a peer or emits anything, and resolves a peer it does not generate
 * against those indexes, checking the descriptor it takes from one against the class files. A peer whose jar carries
 * no index, or an index that is stale about it, is therefore reported by the generator, naming the jar, while a set
 * that holds a machine whose index is stale reaches the processor, which checks the manifest that carries the indexes
 * as a whole. That manifest carries the index of every dependency on the classpath, so a stale one is refused even
 * when nothing in the consumer, {@code other.Note} alone, uses its machine, and so is a current one whose machine
 * passes {@code Machine} an enum the consumer's classpath lacks, which is reported as that missing enum.</p>
 */
class CrossModuleCharacterizationTest {

    private static final TypeName PAYMENTS = new TypeName("pay.Payments");
    private static final TypeName PAYMENT_STATUS = new TypeName("pay.PaymentStatus");

    private static final TypeName SCENARIO = new TypeName("book.Scenario");

    /** The jar of the producer where a test has one alone. */
    private static final Path PAYMENTS_JAR = Path.of("payments.jar");

    /** The sources of one compilation, by the directory of {@code /cross-module-characterization} that holds them. */
    @RequiredArgsConstructor
    private enum Tree {

        /** The machine {@code pay.Payments}. */
        PRODUCER("producer"),

        /** The bookings, which bind the payments as a sub-machine. */
        CONSUMER("consumer"),

        /** A set that holds the payments. */
        SHELF("shelf"),

        /** A class that uses nothing of the producer. */
        UNUSED("unused"),

        /** The bookings with a peer that names no class. */
        UNRESOLVABLE("unresolvable");

        private final String directory;

        private Map<TypeName, String> sources() {
            return FixtureSources.resource("/cross-module-characterization/" + directory);
        }
    }

    private static final UnaryOperator<String> RENAMES_A_STATE =
            (String index) -> index.replace("\"DECLINED\"", "\"REFUSED\"");
    private static final UnaryOperator<String> NAMES_AN_UNDECLARED_STATE_ENUM = (String index) ->
            index.replaceAll("(\"stateType\"\\s*:\\s*)\"pay\\.PaymentStatus\"", "$1\"pay.Gone\"");

    @TempDir
    Path directory;

    /**
     * A peer whose producer jar carries the index its build published is typed from that index: the booking binds the
     * payments of the jar as the sub-machine of {@code DEPOSIT}, and capturing the deposit confirms the booking.
     */
    @Test
    void aConsumerBindsAPeerFromAJar() throws Exception {
        Path jar = publishedProducer(PAYMENTS_JAR, UnaryOperator.identity());

        assertEquals("CONFIRMED CAPTURED", compileAndRun(Tree.CONSUMER.sources(), jar));
    }

    /**
     * The jar that lost its index is reported by the generator as that missing index, at the machine that declares the
     * peer, in words that name the jar.
     */
    @Test
    void aPeerFromAJarWithoutIndexIsReportedAtThatJar() throws Exception {
        Path jar = publishedProducer(PAYMENTS_JAR, UnaryOperator.identity());
        PublishedJars.stripIndex(jar);

        assertRefused(DiagnosticCode.SG602,
                "the peer machine pay.Payments declared by book.Bookings comes from " + jar
                + ", which carries no export index META-INF/graphmaquina/exports.json, so no index this compilation"
                + " reads lists it: package the index the producer's StateGraph build publishes with its classes, or"
                + " rebuild the producer through the complete lifecycle", Tree.CONSUMER.sources(), List.of(jar));
    }

    /**
     * An index that renames a state of the machine is refused by the generator, before it types the pair from it, at
     * the machine that declares the peer, in words that name the jar.
     */
    @Test
    void aPeerFromAJarWithAStaleIndexIsReportedAtThatJar() throws Exception {
        Path jar = publishedProducer(PAYMENTS_JAR, RENAMES_A_STATE);

        assertRefused(DiagnosticCode.SG602,
                "the peer machine pay.Payments declared by book.Bookings comes from " + jar
                + ", whose export index META-INF/graphmaquina/exports.json gives pay.PaymentStatus the states"
                + " [PENDING, CAPTURED, REFUSED], but that enum now declares [PENDING, CAPTURED, DECLINED]: package"
                + " the index the producer's StateGraph build publishes with its classes, or rebuild the producer"
                + " through the complete lifecycle", Tree.CONSUMER.sources(), List.of(jar));
    }

    /**
     * A peer that two jars describe is refused by the generator, before it resolves the peer, in words that name both
     * jars in classpath order.
     */
    @Test
    void aPeerListedByTwoJarsIsRefusedNamingBothJars() throws Exception {
        Path first = publishedProducer(Path.of("a.jar"), UnaryOperator.identity());
        Path second = publishedProducer(Path.of("b.jar"), UnaryOperator.identity());

        assertRefused(DiagnosticCode.SG602,
                "the machine pay.Payments is described by the export indexes of " + first + " and "
                + second + ": keep one artifact of its producer on the classpath", Tree.CONSUMER.sources(),
                List.of(first, second));
    }

    /**
     * A set that holds a machine two jars describe is refused by the generator, before it publishes anything, in words
     * that name both jars in classpath order. The control is the same sources over the first jar alone.
     */
    @Test
    void aSetHoldingAMachineListedByTwoJarsIsRefusedNamingBothJars() throws Exception {
        Path first = publishedProducer(Path.of("a.jar"), UnaryOperator.identity());
        Path second = publishedProducer(Path.of("b.jar"), UnaryOperator.identity());
        assertCompiles(Tree.SHELF.sources(), List.of(first));

        assertRefused(DiagnosticCode.SG602,
                "the machine pay.Payments is described by the export indexes of " + first + " and "
                + second + ": keep one artifact of its producer on the classpath", Tree.SHELF.sources(),
                List.of(first, second));
    }

    /**
     * A set that holds a machine whose index lists a state the enum no longer declares is refused by the
     * processor, and javac reports nothing before it about the vocabulary the generator emitted.
     */
    @Test
    void aSetHoldingAMachineWhoseIndexIsStaleIsRefusedToday() throws Exception {
        Path current = publishedProducer(Path.of("current.jar"), UnaryOperator.identity());
        Path stale = publishedProducer(Path.of("stale.jar"), RENAMES_A_STATE);
        assertCompiles(Tree.SHELF.sources(), List.of(current));

        Compilation.Prepared prepared = Compilation.prepare(Tree.SHELF.sources(), List.of(stale));
        Compilation.Result result = Compilation.compilePrepared(prepared);

        assertEquals(List.of("[" + DiagnosticCode.SG602 + "] the annotation manifest "
                + prepared.generation().annotationManifest()
                + " gives pay.PaymentStatus the states [PENDING, CAPTURED, REFUSED], but that enum now declares"
                + " [PENDING, CAPTURED, DECLINED]"), result.errors(), result.describe());
    }

    /**
     * A jar whose index is stale is refused by the processor even when the consumer uses no machine and no symbol of
     * it: the index renames a state, or names a state enum the classes do not declare. The facade still passes
     * {@code Machine} the enum it passed, {@code pay.PaymentStatus}, and spells {@code pay.Gone} nowhere, so the
     * index alone is at fault. The control is the same consumer over the jar whose index is current.
     */
    @Test
    void aStaleIndexIsRefusedEvenWhenNothingUsesItsMachine() throws Exception {
        assertCompiles(Tree.UNUSED.sources(),
                List.of(publishedProducer(Path.of("current.jar"), UnaryOperator.identity())));

        assertManifestRefused(publishedProducer(Path.of("renamed.jar"), RENAMES_A_STATE),
                "gives pay.PaymentStatus the states [PENDING, CAPTURED, REFUSED], but that enum now declares [PENDING,"
                + " CAPTURED, DECLINED]");
        assertManifestRefused(publishedProducer(Path.of("undeclared.jar"), NAMES_AN_UNDECLARED_STATE_ENUM),
                "describes the machine pay.Payments over the state enum pay.Gone, which this compilation does not"
                + " declare");
    }

    /**
     * A jar whose index is current but whose state enum another jar holds, as a module of the producer that the
     * producer does not expose to its consumers leaves it, is refused by the processor too, since the consumer's
     * classpath lacks that enum, even when the consumer uses no machine of it. The facade still passes
     * {@code Machine} that very enum, so the report names it as missing from this classpath and asks for the
     * dependency that declares it rather than for another index. The control is the same consumer with both jars.
     */
    @Test
    void aStateEnumAJarOffTheClasspathHoldsIsReportedAsMissing() throws Exception {
        assertMissingEnum(Tree.PRODUCER.sources(), PAYMENT_STATUS, "the state enum pay.PaymentStatus");
    }

    /** So is a transition enum another jar holds. */
    @Test
    void aTransitionEnumAJarOffTheClasspathHoldsIsReportedAsMissing() throws Exception {
        assertMissingEnum(Tree.PRODUCER.sources(), new TypeName("pay.PaymentTransition"),
                "the transition enum pay.PaymentTransition");
    }

    /** So is an enum the facade passes to {@code Machine} through a generic supertype of its own jar. */
    @Test
    void anEnumPassedThroughASupertypeIsReportedAsMissing() throws Exception {
        Map<TypeName, String> producer = new LinkedHashMap<>(Tree.PRODUCER.sources());
        String supertype = "extends Machine<Payment, PaymentStatus, PaymentTransition>";
        assertTrue(producer.get(PAYMENTS).contains(supertype));
        producer.put(new TypeName("pay.Base"), "package pay;\nimport io.github.graphmaquina.api.Machine;\n"
                + "public interface Base<E, S extends Enum<S>, T extends Enum<T>> extends Machine<E, S, T> {}\n");
        producer.put(PAYMENTS, producer.get(PAYMENTS).replace(supertype,
                "extends Base<Payment, PaymentStatus, PaymentTransition>"));

        assertMissingEnum(producer, PAYMENT_STATUS, "the state enum pay.PaymentStatus");
    }

    /** A peer literal that names no class is a different refusal from a peer that names a machine of a jar. */
    @Test
    void anUnresolvablePeerLiteralToday() throws Exception {
        Path jar = publishedProducer(PAYMENTS_JAR, UnaryOperator.identity());
        Map<TypeName, String> sources = new LinkedHashMap<>(Tree.CONSUMER.sources());
        sources.putAll(Tree.UNRESOLVABLE.sources());

        assertRefused(DiagnosticCode.SG601,
                "the peer machine nowhere.Missing declared by book.Bookings is unresolved", sources,
                List.of(jar));
    }

    /**
     * The producer compiled on its own into {@code jar}, under the test's directory, packaged with the index
     * {@code index} rewrites.
     */
    private Path publishedProducer(Path jar, UnaryOperator<String> index) throws Exception {
        return PublishedJars.publish(Tree.PRODUCER.sources(), directory.resolve(jar), index);
    }

    /** The generator stops on {@code sources} over {@code classpath} with {@code code} and {@code message}. */
    private static void assertRefused(DiagnosticCode code, String message, Map<TypeName, String> sources,
            List<Path> classpath) {
        CodegenException failure = assertThrows(CodegenException.class,
                () -> Compilation.prepare(sources, classpath));

        assertEquals(code, failure.code());
        assertEquals(message, failure.getMessage());
    }

    /**
     * Compiles {@code sources} over {@code jar} through the whole lifecycle and returns what
     * {@code book.Scenario.run()} returns, with the classes it compiled and the jar's loaded together.
     */
    private static Object compileAndRun(Map<TypeName, String> sources, Path jar) throws Exception {
        Compilation.Prepared prepared = Compilation.prepare(sources, List.of(jar));
        Compilation.Result result = Compilation.compilePrepared(prepared);
        assertTrue(result.success(), result.describe());
        URL[] classes = {prepared.request().classesOutput().toUri().toURL(), jar.toUri().toURL()};
        try (URLClassLoader loader =
                new URLClassLoader(classes, CrossModuleCharacterizationTest.class.getClassLoader())) {
            return Compilation.run(loader.loadClass(SCENARIO.value()));
        }
    }

    /**
     * The consumer that uses nothing of {@code jar} is refused by the processor with the one problem it finds in the
     * annotation manifest, which carries the index of {@code jar}.
     */
    private static void assertManifestRefused(Path jar, String problem) {
        Compilation.Prepared prepared = Compilation.prepare(Tree.UNUSED.sources(), List.of(jar));
        Compilation.Result result = Compilation.compilePrepared(prepared);

        assertEquals(List.of("[" + DiagnosticCode.SG602 + "] the annotation manifest "
                + prepared.generation().annotationManifest() + " " + problem), result.errors(), result.describe());
    }

    /**
     * The consumer that uses nothing of the producer is refused by the processor, over the jar of {@code producer}
     * from which the class file of {@code moved} moved into a jar of its own, as the missing type {@code enumType}
     * describes by its role; with both jars it compiles.
     */
    private void assertMissingEnum(Map<TypeName, String> producer, TypeName moved, String enumType) throws Exception {
        Path jar = PublishedJars.publish(producer, directory.resolve("split.jar"), UnaryOperator.identity());
        Path enums = PublishedJars.moved(jar, moved, directory.resolve("enums.jar"));
        assertCompiles(Tree.UNUSED.sources(), List.of(jar, enums));

        assertManifestRefused(jar, "describes the machine pay.Payments over " + enumType + ", which that machine passes"
                + " to Machine but this compilation's classpath does not declare: add the dependency that declares"
                + " that type to this compilation's classpath, or rebuild the producer through the complete lifecycle"
                + " if its own artifact should carry it");
    }

    /** The control of a refusal: the same sources compile over the one jar that carries no fault. */
    private static void assertCompiles(Map<TypeName, String> sources, List<Path> classpath) {
        Compilation.Result result = Compilation.compilePrepared(Compilation.prepare(sources, classpath));

        assertTrue(result.success(), result.describe());
    }
}
