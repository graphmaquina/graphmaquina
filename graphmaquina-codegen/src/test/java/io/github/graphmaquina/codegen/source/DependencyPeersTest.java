package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.GenerationFiles;
import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.ToolVersion;
import io.github.graphmaquina.codegen.emit.ApiEmitter;
import io.github.graphmaquina.codegen.manifest.DependencyExports;
import io.github.graphmaquina.codegen.manifest.ExportIndex;
import io.github.graphmaquina.codegen.manifest.PublishedEntries;
import io.github.graphmaquina.codegen.manifest.PublishedIndex;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies how a declared peer that this compilation does not generate is resolved against the export indexes of the
 * dependencies: the one index that describes it gives its descriptor, once however many owners declare it; a
 * {@code @GenerateGraphApi} machine of a jar or a directory of classes whose index is missing or does not list it is
 * reported with {@code SG602}, naming that entry; any other type, a type of the sources among them, is refused with
 * {@code SG608}; and a machine this compilation generates that an index also describes is refused with {@code SG602}
 * before any peer is resolved. A descriptor is used only once its class files agree with it, its enums declaring the
 * constants it lists and its facade extending {@code Machine} over them, which is {@code SG602} otherwise, naming the
 * enum the classpath does not declare, or a supertype it does not declare when none it declares reaches
 * {@code Machine}, and once the package of each owner can name the peer and its state enum, nested or not, which is
 * {@code SG608} or {@code SG603} otherwise.
 *
 * <p>The producer {@code pay.Payments} is compiled by javac alone and packed with an index written from a descriptor
 * that matches its class files, so nothing but the generator under test reads it; a test that needs a stale index
 * packs one written from a descriptor that does not.</p>
 */
class DependencyPeersTest {

    private static final GraphDescriptor PAYMENTS = new GraphDescriptor(new TypeName("pay.Payments"),
            new PackageName("pay"), new RenderedType("pay.Payment"), new TypeName("pay.PaymentStatus"),
            List.of(new StateName("PENDING"), new StateName("CAPTURED"), new StateName("DECLINED")),
            new TypeName("pay.PaymentTransition"), List.of(new TransitionName("CAPTURE"),
            new TransitionName("DECLINE")), List.of(),
            new SourceLocation(new SourcePath("src/main/java/pay/Payments.java"), 5L, 1L));

    @TempDir
    Path project;

    private Path jar;

    @BeforeEach
    void publishTheProducer() throws IOException {
        jar = ProducerJars.producer(project.resolve("producer"), producer(), index(PAYMENTS),
                project.resolve("libs/payments.jar")).toAbsolutePath().normalize();
    }

    @Test
    void resolvesAPeerOneDependencyIndexDescribes() throws IOException {
        Bootstrap.Inspection inspection = read(Map.of("book.Bookings", owner("book", "Bookings", "pay.Payments")));

        assertEquals(List.of(PAYMENTS), inspection.dependencyPeers());
        assertEquals(List.of(jar), inspection.dependencies().stream().map(PublishedIndex::entry).toList());
    }

    @Test
    void refusesAPeerThatIsNoMachine() {
        CodegenException failure = assertThrows(CodegenException.class,
                () -> read(Map.of("book.Bookings", owner("book", "Bookings", "pay.Payment"))));

        assertEquals(DiagnosticCode.SG608, failure.code());
        assertEquals("the peer machine pay.Payment declared by book.Bookings is not a @GenerateGraphApi machine of"
                + " this compilation or of a dependency export index", failure.getMessage());
        assertEquals(new SourcePath("src/book/Bookings.java"), failure.location().orElseThrow().path());
    }

    /**
     * The same for a type of a dependency, with or without an annotation of its own: only {@code @GenerateGraphApi}
     * makes a type whose jar has no index that lists it a machine the user can publish one for.
     */
    @Test
    void refusesAnAnnotatedTypeOfAJarThatIsNoMachine() {
        Map<String, String> sources = new LinkedHashMap<>(producer());
        sources.put("pay.Ledger", "package pay;\n@Deprecated\npublic interface Ledger {}\n");
        Path library = SourceFiles.compileToJar(project.resolve("ledger"), sources, project.resolve("libs/ledger.jar"));

        CodegenException failure = assertThrows(CodegenException.class,
                () -> read(Map.of("book.Bookings", owner("book", "Bookings", "pay.Ledger")), library));

        assertEquals(DiagnosticCode.SG608, failure.code());
        assertEquals("the peer machine pay.Ledger declared by book.Bookings is not a @GenerateGraphApi machine of"
                + " this compilation or of a dependency export index", failure.getMessage());
    }

    /**
     * A manifest knows a peer by its canonical name alone, so a machine of this compilation that shares the name of
     * the peer, here a member type of the class {@code pay} of the unnamed package, would be taken for it. The peer
     * is refused as such, not as a machine whose jar lacks an index: publishing one would not help.
     */
    @Test
    void refusesAMachineOfAJarThatSharesItsNameWithAMachineOfThisCompilation() {
        Path bare = SourceFiles.compileToJar(project.resolve("bare"), producer(), project.resolve("libs/bare.jar"));
        Map<String, String> sources = new LinkedHashMap<>(bookings());
        sources.put("pay", """
            public class pay {
                @io.github.graphmaquina.annotation.GenerateGraphApi
                public interface Payments
                        extends io.github.graphmaquina.api.Machine<Object, Thread.State, java.time.DayOfWeek> {}
            }
            """);

        CodegenException failure = assertThrows(CodegenException.class, () -> read(sources, bare));

        assertEquals(DiagnosticCode.SG608, failure.code());
        assertEquals("the peer machine pay.Payments declared by book.Bookings is not a @GenerateGraphApi machine of"
                + " this compilation or of a dependency export index", failure.getMessage());
    }

    @Test
    void refusesALocalMachineADependencyAlsoDescribes() {
        Map<String, String> sources = new LinkedHashMap<>(producer());
        sources.put("book.Bookings", owner("book", "Bookings", "pay.Payments"));

        CodegenException failure = assertThrows(CodegenException.class, () -> read(sources));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("the machine pay.Payments is generated by this compilation and also described by the export"
                + " index of " + jar, failure.getMessage());
        assertEquals(new SourcePath("src/pay/Payments.java"), failure.location().orElseThrow().path());
    }

    /** The refusal does not depend on a peer: a machine described twice is refused whether or not one is declared. */
    @Test
    void refusesALocalMachineADependencyAlsoDescribesThoughNoOwnerDeclaresIt() {
        CodegenException failure = assertThrows(CodegenException.class, () -> read(producer()));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("the machine pay.Payments is generated by this compilation and also described by the export"
                + " index of " + jar, failure.getMessage());
    }

    /**
     * The duplicate is refused before any peer is resolved: here the owner's peer is the duplicated machine, whose
     * state enum the owner's package cannot name, which the control without the dependency reports.
     */
    @Test
    void refusesALocalMachineADependencyAlsoDescribesBeforeAnInaccessiblePeer() {
        Map<String, String> sources = new LinkedHashMap<>(producer());
        sources.put("pay.PaymentStatus", "package pay;\nenum PaymentStatus { PENDING, CAPTURED, DECLINED }\n");
        sources.put("book.Bookings", owner("book", "Bookings", "pay.Payments"));
        GenerationRequest request = request(sources);
        CodegenException control = assertThrows(CodegenException.class, () -> Bootstrap.read(request));
        assertEquals(DiagnosticCode.SG608, control.code());
        assertEquals("the peer machine pay.Payments declared by book.Bookings cannot be named from package book,"
                + " where its pair vocabulary is generated: pay.PaymentStatus is not public and belongs to package"
                + " pay", control.getMessage());

        CodegenException failure = assertThrows(CodegenException.class,
                () -> Bootstrap.read(request, DependencyExports.read(request.classpath())));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("the machine pay.Payments is generated by this compilation and also described by the export"
                + " index of " + jar, failure.getMessage());
    }

    /** Nor is a peer literal resolved first: one that names no type does not hide the duplicate. */
    @Test
    void refusesALocalMachineADependencyAlsoDescribesBeforeAnUnresolvedPeer() {
        Map<String, String> sources = new LinkedHashMap<>(producer());
        sources.put("book.Bookings", owner("book", "Bookings", "nowhere.Missing"));

        CodegenException failure = assertThrows(CodegenException.class, () -> read(sources));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals(new SourcePath("src/pay/Payments.java"), failure.location().orElseThrow().path());
    }

    /**
     * A peer that is a type of the sources is no machine of a dependency, even when an index describes a machine of
     * its name: only a type read from the classpath takes the descriptor of an index.
     */
    @Test
    void refusesASourceTypeThatIsNoMachineThoughAnIndexDescribesItsName() {
        CodegenException failure = assertThrows(CodegenException.class, () -> read(Map.of(
                "book.Bookings", owner("book", "Bookings", "pay.Payments"),
                "pay.Payments", """
                    package pay;
                    import io.github.graphmaquina.api.Machine;
                    public interface Payments extends Machine<Payment, PaymentStatus, PaymentTransition> {}
                    """)));

        assertEquals(DiagnosticCode.SG608, failure.code());
        assertEquals("the peer machine pay.Payments declared by book.Bookings is not a @GenerateGraphApi machine of"
                + " this compilation or of a dependency export index", failure.getMessage());
        assertEquals(new SourcePath("src/book/Bookings.java"), failure.location().orElseThrow().path());
    }

    /**
     * A machine of a jar that carries no export index is reported as that missing index, at the machine that declares
     * it a peer, naming the jar.
     */
    @Test
    void reportsAMachinePeerFromAJarWithoutIndex() {
        Path bare = SourceFiles.compileToJar(project.resolve("bare"), producer(), project.resolve("libs/bare.jar"))
                .toAbsolutePath().normalize();

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), bare));

        assertUnlisted(failure, bare, ", which carries no export index " + GenerationFiles.PUBLISHED_INDEX);
    }

    /** A machine of a jar whose index lists only another machine is reported as that stale index. */
    @Test
    void reportsAMachinePeerTheIndexOfItsJarDoesNotList() throws IOException {
        GraphDescriptor refunds =
                new GraphDescriptor(new TypeName("pay.Refunds"), new PackageName("pay"),
                new RenderedType("pay.Payment"),
                new TypeName("pay.PaymentStatus"),
                List.of(new StateName("PENDING"), new StateName("CAPTURED"), new StateName("DECLINED")),
                new TypeName("pay.PaymentTransition"),
                List.of(new TransitionName("CAPTURE"), new TransitionName("DECLINE")),
                List.of(), new SourceLocation(new SourcePath("src/main/java/pay/Refunds.java"), 5L, 1L));
        Path stale = ProducerJars.producer(project.resolve("stale"), producer(), index(refunds),
                project.resolve("libs/stale.jar")).toAbsolutePath().normalize();

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), stale));

        assertUnlisted(failure, stale, ", whose export index " + GenerationFiles.PUBLISHED_INDEX
                + " does not list it, so that index is stale or another build's");
    }

    /** A producer that is a directory of classes is such an entry too, and the report names that directory. */
    @Test
    void reportsAMachinePeerFromADirectoryWithoutIndex() throws IOException {
        SourceFiles.compileToJar(project.resolve("directory"), producer(), project.resolve("libs/unused.jar"));
        Path classes = project.resolve("directory/jar-classes").toRealPath();

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), classes));

        assertUnlisted(failure, classes, ", which carries no export index " + GenerationFiles.PUBLISHED_INDEX);
    }

    /**
     * A machine whose jar carries an index that lists it, read without the indexes of the dependencies, is a machine
     * that no index this compilation reads lists.
     */
    @Test
    void reportsAMachinePeerThatNoIndexItReadsLists() {
        GenerationRequest request = request(bookings());

        CodegenException failure = assertThrows(CodegenException.class, () -> Bootstrap.read(request, List.of()));

        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("the peer machine pay.Payments declared by book.Bookings is a @GenerateGraphApi machine that no"
                + " export index this compilation reads lists: package the index the producer's StateGraph build"
                + " publishes with its classes, or rebuild the producer through the complete lifecycle",
                failure.getMessage());
        assertEquals(new SourcePath("src/book/Bookings.java"), failure.location().orElseThrow().path());
    }

    /**
     * A machine whose class a previous run left in this compilation's own class output, with no source left to declare
     * it, is no dependency: it is refused as a type that is no machine of this compilation or of a dependency, never
     * reported as the missing index of that output.
     */
    @Test
    void refusesAMachineOfItsOwnClassOutputAsNoMachine() {
        Path classes = project.resolve("classes");
        SourceFiles.Compilation previous =
                SourceFiles.compileStrict(SourceFiles.write(project.resolve("previous"), producer()), classes);
        assertTrue(previous.success(), () -> previous.messages().toString());

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), classes));

        assertEquals(DiagnosticCode.SG608, failure.code());
        assertEquals("the peer machine pay.Payments declared by book.Bookings is not a @GenerateGraphApi machine of"
                + " this compilation or of a dependency export index", failure.getMessage());
        assertEquals(new SourcePath("src/book/Bookings.java"), failure.location().orElseThrow().path());
    }

    /** Each owner has the pair vocabulary over the peer, while the peer itself is resolved once. */
    @Test
    void twoOwnersShareOnePeerFromAJar() throws IOException {
        Bootstrap.Inspection inspection = read(Map.of("book.Bookings", owner("book", "Bookings", "pay.Payments"),
                "sub.Subscriptions", owner("sub", "Subscriptions", "pay.Payments")));

        assertEquals(List.of(PAYMENTS), inspection.dependencyPeers());
        List<TypeName> annotations = ApiEmitter.annotationTypes(inspection.model(), inspection.dependencyPeers());
        assertTrue(annotations.contains(new TypeName("book.BookingsPayments.Watch")), annotations::toString);
        assertTrue(annotations.contains(new TypeName("sub.SubscriptionsPayments.Watch")), annotations::toString);
    }

    /** An index that gives the state enum of the peer other constants than its class file declares is stale. */
    @Test
    void refusesAPeerWhoseIndexListsOtherStates() throws IOException {
        Path stale = published("states", producer(), payments("pay.PaymentStatus",
                List.of(new StateName("PENDING"), new StateName("CAPTURED"), new StateName("REFUSED")),
                "pay.PaymentTransition", PAYMENTS.transitions()));

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), stale));

        assertStale(failure, stale, "gives pay.PaymentStatus the states [PENDING, CAPTURED, REFUSED], but that enum"
                + " now declares [PENDING, CAPTURED, DECLINED]");
    }

    /** So is one that does that to the transition enum, which the pair vocabulary does not name. */
    @Test
    void refusesAPeerWhoseIndexListsOtherTransitions() throws IOException {
        Path stale = published("transitions", producer(), payments("pay.PaymentStatus", PAYMENTS.states(),
                "pay.PaymentTransition", List.of(new TransitionName("CAPTURE"), new TransitionName("REFUND"))));

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), stale));

        assertStale(failure, stale, "gives pay.PaymentTransition the transitions [CAPTURE, REFUND], but that enum"
                + " now declares [CAPTURE, DECLINE]");
    }

    /**
     * An index that describes the peer over a state enum its facade no longer extends {@code Machine} with is stale,
     * though that enum is still in the jar, unchanged, with the constants the index lists.
     */
    @Test
    void refusesAPeerWhoseFacadeNoLongerUsesTheIndexedEnums() throws IOException {
        Map<String, String> sources = new LinkedHashMap<>(producer());
        sources.put("pay.OldStatus", "package pay;\npublic enum OldStatus { PENDING, CAPTURED, DECLINED }\n");
        Path stale = published("facade", sources, payments("pay.OldStatus", PAYMENTS.states(),
                "pay.PaymentTransition", PAYMENTS.transitions()));

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), stale));

        assertStale(failure, stale, "describes it over pay.OldStatus and pay.PaymentTransition, but it extends"
                + " Machine over pay.PaymentStatus and pay.PaymentTransition");
    }

    /** So is one that does that to the transition enum, though the pair vocabulary does not name it. */
    @Test
    void refusesAPeerWhoseFacadeNoLongerUsesTheIndexedTransitionEnum() throws IOException {
        Map<String, String> sources = new LinkedHashMap<>(producer());
        sources.put("pay.OldTransition", "package pay;\npublic enum OldTransition { CAPTURE, DECLINE }\n");
        Path stale = published("transition-facade", sources, payments("pay.PaymentStatus", PAYMENTS.states(),
                "pay.OldTransition", PAYMENTS.transitions()));

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), stale));

        assertStale(failure, stale, "describes it over pay.PaymentStatus and pay.OldTransition, but it extends"
                + " Machine over pay.PaymentStatus and pay.PaymentTransition");
    }

    /** So is one beside classes whose state type, as the facade passes it to {@code Machine}, is no longer an enum. */
    @Test
    void refusesAPeerWhoseStateTypeIsNoLongerAnEnum() throws IOException {
        Path stale = published("unenumed", producer(), PAYMENTS);
        SourceFiles.compileToJar(project.resolve("class"),
                Map.of("pay.PaymentStatus", "package pay;\npublic final class PaymentStatus {}\n"),
                project.resolve("libs/class.jar"));
        try (FileSystem archive = FileSystems.newFileSystem(stale)) {
            Files.copy(project.resolve("class/jar-classes/pay/PaymentStatus.class"),
                    archive.getPath("pay/PaymentStatus.class"), StandardCopyOption.REPLACE_EXISTING);
        }

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), stale));

        assertStale(failure, stale, "describes it over pay.PaymentStatus and pay.PaymentTransition, but it does not"
                + " extend Machine over two enums the classpath declares");
    }

    /** So is one whose transition type is no longer an enum, though the enum the index lists had the same name. */
    @Test
    void refusesAPeerWhoseTransitionTypeIsNoLongerAnEnum() throws IOException {
        Path stale = published("untransitioned", producer(), payments("pay.PaymentStatus",
                List.of(new StateName("PENDING"), new StateName("CAPTURED"), new StateName("DECLINED")),
                "pay.PaymentTransition", List.of()));
        SourceFiles.compileToJar(project.resolve("class"),
                Map.of("pay.PaymentTransition", "package pay;\npublic final class PaymentTransition {}\n"),
                project.resolve("libs/class.jar"));
        try (FileSystem archive = FileSystems.newFileSystem(stale)) {
            Files.copy(project.resolve("class/jar-classes/pay/PaymentTransition.class"),
                    archive.getPath("pay/PaymentTransition.class"), StandardCopyOption.REPLACE_EXISTING);
        }

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), stale));

        assertStale(failure, stale, "describes it over pay.PaymentStatus and pay.PaymentTransition, but it does not"
                + " extend Machine over two enums the classpath declares");
    }

    /** So is one that describes a peer whose facade no longer extends {@code Machine} at all. */
    @Test
    void refusesAPeerWhoseFacadeNoLongerExtendsMachine() throws IOException {
        Map<String, String> sources = new LinkedHashMap<>(producer());
        sources.put("pay.Payments", """
            package pay;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            @GenerateGraphApi
            public interface Payments {}
            """);
        Path stale = published("unmachined", sources, PAYMENTS);

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), stale));

        assertStale(failure, stale, "describes it over pay.PaymentStatus and pay.PaymentTransition, but it does not"
                + " extend Machine over two enums the classpath declares");
    }

    /** So is one beside a facade that now passes a type variable to {@code Machine} as its state enum. */
    @Test
    void refusesAPeerWhoseFacadePassesATypeVariableAsItsStateType() throws IOException {
        Map<String, String> sources = new LinkedHashMap<>(producer());
        sources.put("pay.Payments", """
            package pay;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi
            public interface Payments<S extends Enum<S>> extends Machine<Payment, S, PaymentTransition> {}
            """);
        Path stale = published("generic", sources, PAYMENTS);

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), stale));

        assertStale(failure, stale, "describes it over pay.PaymentStatus and pay.PaymentTransition, but it does not"
                + " extend Machine over two enums the classpath declares");
    }

    /** So is one beside a facade that extends {@code Machine} as a raw type, which binds no enum. */
    @Test
    void refusesAPeerWhoseFacadeExtendsARawMachine() throws IOException {
        Map<String, String> sources = new LinkedHashMap<>(producer());
        sources.put("pay.Payments", """
            package pay;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi
            @SuppressWarnings("rawtypes")
            public interface Payments extends Machine {}
            """);
        Path stale = published("raw", sources, PAYMENTS);

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), stale));

        assertStale(failure, stale, "describes it over pay.PaymentStatus and pay.PaymentTransition, but it does not"
                + " extend Machine over two enums the classpath declares");
    }

    /** So is one beside a facade that extends, as a raw type, the supertype through which it reaches it. */
    @Test
    void refusesAPeerWhoseFacadeExtendsARawSupertypeOfMachine() throws IOException {
        Path stale = published("raw-based", based("Base"), PAYMENTS);

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), stale));

        assertStale(failure, stale, "describes it over pay.PaymentStatus and pay.PaymentTransition, but it does not"
                + " extend Machine over two enums the classpath declares");
    }

    /**
     * A peer whose enums another jar holds, as a sibling module of the producer that the producer does not expose to
     * its consumers leaves them, is no stale index: without that jar the report names the state type this classpath
     * lacks and asks for the dependency that declares it. The control is the same two jars on the classpath.
     */
    @Test
    void reportsAPeerWhoseEnumsAJarOffTheClasspathHolds() throws IOException {
        Path payments = published("split", producer(), PAYMENTS);
        Path enums = project.resolve("libs/enums.jar");
        ProducerJars.moved(payments, "pay/PaymentStatus.class", enums);
        ProducerJars.moved(payments, "pay/PaymentTransition.class", enums);
        assertEquals(List.of(PAYMENTS), read(bookings(), List.of(payments, enums)).dependencyPeers());

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), payments));

        assertUndeclared(failure, payments, "the state type pay.PaymentStatus");
    }

    /**
     * Classes that lack the state enum the facade passes to {@code Machine}, as a jar an assembly step damaged leaves
     * them, are reported the same way: the generator cannot tell a type a jar lost from one another jar holds.
     */
    @Test
    void reportsAPeerWhoseStateTypeTheClasspathLacks() throws IOException {
        Path lacking = published("lacking", producer(), PAYMENTS);
        try (FileSystem archive = FileSystems.newFileSystem(lacking)) {
            Files.delete(archive.getPath("pay/PaymentStatus.class"));
        }

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), lacking));

        assertUndeclared(failure, lacking, "the state type pay.PaymentStatus");
    }

    /** So are classes that lack only the transition enum, which the pair vocabulary does not name. */
    @Test
    void reportsAPeerWhoseTransitionTypeTheClasspathLacks() throws IOException {
        Path lacking = published("lacking-transition", producer(), PAYMENTS);
        try (FileSystem archive = FileSystems.newFileSystem(lacking)) {
            Files.delete(archive.getPath("pay/PaymentTransition.class"));
        }

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), lacking));

        assertUndeclared(failure, lacking, "the transition type pay.PaymentTransition");
    }

    /**
     * Nor is one whose facade reaches {@code Machine} only through a supertype another jar holds: the generator skips
     * a supertype it cannot resolve, so nothing binds the enums, and without that jar the report names that supertype
     * and asks for the dependency that declares it. The control is the same two jars on the classpath.
     */
    @Test
    void reportsAPeerWhoseSupertypeAJarOffTheClasspathHolds() throws IOException {
        Path payments = published("based", based("Base<Payment, PaymentStatus, PaymentTransition>"), PAYMENTS);
        Path bases = ProducerJars.moved(payments, "pay/Base.class", project.resolve("libs/bases.jar"));
        assertEquals(List.of(PAYMENTS), read(bookings(), List.of(payments, bases)).dependencyPeers());

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), payments));

        assertMissing(failure, payments, "its supertype pay.Base is missing from this classpath, and it reaches"
                + " Machine through no supertype this classpath declares");
    }

    /**
     * So is a supertype the facade reaches through another, here one that is not generic: the report names it as its
     * class file spells it.
     */
    @Test
    void reportsAPeerWhoseIndirectSupertypeTheClasspathLacks() throws IOException {
        Map<String, String> sources = new LinkedHashMap<>(producer());
        sources.put("pay.Base", "package pay;\nimport io.github.graphmaquina.api.Machine;\n"
                + "public interface Base extends Machine<Payment, PaymentStatus, PaymentTransition> {}\n");
        sources.put("pay.Middle", "package pay;\npublic interface Middle extends Base {}\n");
        sources.put("pay.Payments", "package pay;\nimport io.github.graphmaquina.annotation.GenerateGraphApi;\n"
                + "@GenerateGraphApi\npublic interface Payments extends Middle {}\n");
        Path lacking = published("middled", sources, PAYMENTS);
        try (FileSystem archive = FileSystems.newFileSystem(lacking)) {
            Files.delete(archive.getPath("pay/Base.class"));
        }

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), lacking));

        assertMissing(failure, lacking, "its supertype pay.Base is missing from this classpath, and it reaches"
                + " Machine through no supertype this classpath declares");
    }

    /**
     * The pair vocabulary is generated in the owner's package and names the peer's state enum, so a peer from a jar
     * whose state enum is not public is refused at the owner, as a peer of the same compilation is.
     */
    @Test
    void refusesAPeerWhoseStateTypeTheOwnersPackageCannotName() throws IOException {
        Map<String, String> sources = new LinkedHashMap<>(producer());
        sources.put("pay.PaymentStatus", "package pay;\nenum PaymentStatus { PENDING, CAPTURED, DECLINED }\n");
        Path hidden = published("hidden", sources, PAYMENTS);

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), hidden));

        assertUnnameable(failure, "pay.PaymentStatus is not public and belongs to package pay");
    }

    /**
     * A peer from a jar whose enums are public member types of its public entity is typed from its index, and the
     * pair vocabulary names its state enum by its canonical name.
     */
    @Test
    void resolvesAPeerWhoseEnumsAreNestedInItsEntity() throws IOException {
        GraphDescriptor nested = payments("pay.Payment.Status", PAYMENTS.states(), "pay.Payment.Step",
                PAYMENTS.transitions());
        Path producer = published("nested", nestedProducer("public final class Payment {\n"
                + "public enum Status { PENDING, CAPTURED, DECLINED }\npublic enum Step { CAPTURE, DECLINE }\n}\n"),
                nested);

        Bootstrap.Inspection inspection = read(bookings(), producer);

        assertEquals(List.of(nested), inspection.dependencyPeers());
        String vocabulary = ApiEmitter.emit(inspection.model(), inspection.dependencyPeers(),
                new CompilationId("book:test:main"))
                .stream()
                .filter((GeneratedSource source) ->
                        source.qualifiedName().equals(new TypeName("book.BookingsPayments")))
                .findFirst().orElseThrow().content();
        assertTrue(vocabulary.contains("pay.Payment.Status"), vocabulary);
    }

    /** A nested state enum that is not public cannot be named from the owner's package either. */
    @Test
    void refusesAPeerWhoseNestedStateTypeTheOwnersPackageCannotName() throws IOException {
        Path producer = published("nested-hidden", nestedProducer("public final class Payment {\n"
                + "enum Status { PENDING, CAPTURED, DECLINED }\npublic enum Step { CAPTURE, DECLINE }\n}\n"),
                payments("pay.Payment.Status", PAYMENTS.states(), "pay.Payment.Step", PAYMENTS.transitions()));

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), producer));

        assertUnnameable(failure, "pay.Payment.Status is not public and belongs to package pay");
    }

    /**
     * Nor can a public state enum nested in a class that is not public: every declaration from the enum outwards is
     * read from the class files of the jar.
     */
    @Test
    void refusesAPeerWhoseStateTypeIsNestedInAClassTheOwnersPackageCannotName() throws IOException {
        Path producer = published("holder-hidden", nestedProducer("final class Payment {\n"
                + "public enum Status { PENDING, CAPTURED, DECLINED }\npublic enum Step { CAPTURE, DECLINE }\n}\n"),
                payments("pay.Payment.Status", PAYMENTS.states(), "pay.Payment.Step", PAYMENTS.transitions()));

        CodegenException failure = assertThrows(CodegenException.class, () -> read(bookings(), producer));

        assertUnnameable(failure, "pay.Payment is not public and belongs to package pay");
    }

    /**
     * A type of the owner's package named like the package of a peer from a jar obscures that package in the pair
     * vocabulary, which is refused at the owner, naming it, as for a peer of the same compilation.
     */
    @Test
    void refusesAPeerWhosePackageTheOwnersPackageObscures() {
        CodegenException failure = assertThrows(CodegenException.class, () -> read(Map.of(
                "book.pay", "package book; public class pay {}",
                "book.Bookings", importingOwner("book", "Bookings"))));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertEquals("the pair vocabulary generated for the machine book.Bookings over pay.Payments in package book"
                + " cannot name pay.Payments: the type book.pay obscures the package pay there", failure.getMessage());
        assertEquals(new SourcePath("src/book/Bookings.java"), failure.location().orElseThrow().path());
    }

    /**
     * Each owner of a peer from a jar is checked against it, not only the first: here the first owner,
     * {@code book.Bookings}, can name the peer, and the second, {@code sub.Subscriptions}, cannot.
     */
    @Test
    void refusesAPeerOnlyTheSecondOwnersPackageCannotName() {
        CodegenException failure = assertThrows(CodegenException.class, () -> read(Map.of(
                "book.Bookings", owner("book", "Bookings", "pay.Payments"),
                "sub.pay", "package sub; public class pay {}",
                "sub.Subscriptions", importingOwner("sub", "Subscriptions"))));

        assertEquals(DiagnosticCode.SG603, failure.code());
        assertEquals("the pair vocabulary generated for the machine sub.Subscriptions over pay.Payments in package"
                + " sub cannot name pay.Payments: the type sub.pay obscures the package pay there",
                failure.getMessage());
        assertEquals(new SourcePath("src/sub/Subscriptions.java"), failure.location().orElseThrow().path());
    }

    /** Reads {@code sources} as {@link #request} gives them, with the indexes its classpath publishes. */
    private Bootstrap.Inspection read(Map<String, String> sources) throws IOException {
        return read(sources, jar);
    }

    /** The same, with {@code producer} on the classpath in place of the producer's jar. */
    private Bootstrap.Inspection read(Map<String, String> sources, Path producer) throws IOException {
        return read(sources, List.of(producer));
    }

    /** The same, with the entries of {@code producer}, in order, on the classpath in place of the producer's jar. */
    private Bootstrap.Inspection read(Map<String, String> sources, List<Path> producer) throws IOException {
        GenerationRequest request = request(sources, producer);
        return Bootstrap.read(request, DependencyExports.read(request.classpath()));
    }

    /**
     * A request over {@code sources}, written under {@code src}, on the test classpath and the producer's jar, whose
     * class output is {@code classes}.
     */
    private GenerationRequest request(Map<String, String> sources) {
        return request(sources, List.of(jar));
    }

    /** The same, with the entries of {@code producer}, in order, on the classpath in place of the producer's jar. */
    private GenerationRequest request(Map<String, String> sources, List<Path> producer) {
        Path root = project.resolve("src");
        SourceFiles.write(root, sources);
        List<Path> classpath = new ArrayList<>(SourceFiles.classpath());
        classpath.addAll(producer);
        return new GenerationRequest(project, List.of(root), classpath, project.resolve("generated"),
                project.resolve("processor-generated"), project.resolve("classes"), project.resolve("work"),
                new CompilationId("book:test:main"));
    }

    /**
     * Asserts that {@code failure} reports the peer {@code pay.Payments} of {@code book.Bookings} at that owner as the
     * export index of {@code entry}, which is missing or does not list it, in the words that {@code variant} tells.
     */
    private static void assertUnlisted(CodegenException failure, Path entry, String variant) {
        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("the peer machine pay.Payments declared by book.Bookings"
                + PublishedEntries.unlistedReason(entry, new TypeName("pay.Payments")).orElseThrow(),
                failure.getMessage());
        assertTrue(failure.getMessage().contains(" comes from " + entry + variant), failure::getMessage);
        assertEquals(new SourcePath("src/book/Bookings.java"), failure.location().orElseThrow().path());
    }

    /**
     * Asserts that {@code failure} reports the peer {@code pay.Payments} of {@code book.Bookings} at that owner as the
     * export index of {@code entry}, which describes it otherwise than its class files do, in the words of
     * {@code discrepancy}.
     */
    private static void assertStale(CodegenException failure, Path entry, String discrepancy) {
        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("the peer machine pay.Payments declared by book.Bookings comes from " + entry + ", whose export"
                + " index META-INF/graphmaquina/exports.json " + discrepancy + PublishedEntries.REMEDY,
                failure.getMessage());
        assertEquals(new SourcePath("src/book/Bookings.java"), failure.location().orElseThrow().path());
    }

    /**
     * Asserts that {@code failure} reports the peer {@code pay.Payments} of {@code book.Bookings} at that owner as a
     * machine of {@code entry} that passes {@code Machine} {@code type}, named by its role, which this classpath does
     * not declare.
     */
    private static void assertUndeclared(CodegenException failure, Path entry, String type) {
        assertMissing(failure, entry, type + " that it passes to Machine is missing from this classpath");
    }

    /**
     * Asserts that {@code failure} reports the peer {@code pay.Payments} of {@code book.Bookings} at that owner as a
     * machine of {@code entry} of which this classpath lacks what {@code missing} says, a type it does not declare.
     */
    private static void assertMissing(CodegenException failure, Path entry, String missing) {
        assertEquals(DiagnosticCode.SG602, failure.code());
        assertEquals("the peer machine pay.Payments declared by book.Bookings comes from " + entry + ", but " + missing
                + ": add the dependency that declares that type to this compilation's classpath, or rebuild the"
                + " producer through the complete lifecycle if its own artifact should carry it", failure.getMessage());
        assertEquals(new SourcePath("src/book/Bookings.java"), failure.location().orElseThrow().path());
    }

    /**
     * Asserts that {@code failure} refuses the peer {@code pay.Payments} of {@code book.Bookings} at that owner, as a
     * peer whose types the package {@code book} cannot name, for {@code reason}.
     */
    private static void assertUnnameable(CodegenException failure, String reason) {
        assertEquals(DiagnosticCode.SG608, failure.code());
        assertEquals("the peer machine pay.Payments declared by book.Bookings cannot be named from package book,"
                + " where its pair vocabulary is generated: " + reason, failure.getMessage());
        assertEquals(new SourcePath("src/book/Bookings.java"), failure.location().orElseThrow().path());
    }

    /** The jar {@code libs/<name>.jar} of {@code sources}, compiled by javac alone, published with {@code graph}. */
    private Path published(String name, Map<String, String> sources, GraphDescriptor graph) throws IOException {
        return ProducerJars.producer(project.resolve(name), sources, index(graph),
                project.resolve("libs/" + name + ".jar")).toAbsolutePath().normalize();
    }

    /**
     * The descriptor of {@code pay.Payments} over {@code stateType} and {@code transitionType}, with the constants an
     * index lists.
     */
    private static GraphDescriptor payments(String stateType, List<StateName> states, String transitionType,
            List<TransitionName> transitions) {
        return new GraphDescriptor(new TypeName("pay.Payments"), new PackageName("pay"),
                new RenderedType("pay.Payment"), new TypeName(stateType), states, new TypeName(transitionType),
                transitions, List.of(), PAYMENTS.origin());
    }

    /** The export index of a producer that describes {@code graph} alone. */
    private static ExportIndex index(GraphDescriptor graph) {
        GenerationModel model = new GenerationModel(List.of(graph), List.of());
        return new ExportIndex(GenerationFiles.SCHEMA_VERSION, ToolVersion.current(),
                new CompilationId("pay:payments:main"), model,
                ApiEmitter.annotationTypes(model));
    }

    /** The machine {@code book.Bookings}, which declares {@code pay.Payments} its peer. */
    private static Map<String, String> bookings() {
        return Map.of("book.Bookings", owner("book", "Bookings", "pay.Payments"));
    }

    /**
     * A machine {@code name} of {@code packageName} that declares {@code peer} its peer. Its own types are the JDK's,
     * which is all the bootstrap needs to resolve it.
     */
    private static String owner(String packageName, String name, String peer) {
        return """
            package %s;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.annotation.GraphPeers;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi
            @GraphPeers(%s.class)
            public interface %s extends Machine<Object, Thread.State, java.time.DayOfWeek> {}
            """.formatted(packageName, peer, name);
    }

    /**
     * A machine {@code name} of {@code packageName} that imports {@code pay.Payments} and declares it its peer by its
     * simple name, so that a type of {@code packageName} named {@code pay} does not hide the peer itself.
     */
    private static String importingOwner(String packageName, String name) {
        return """
            package %s;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.annotation.GraphPeers;
            import io.github.graphmaquina.api.Machine;
            import pay.Payments;
            @GenerateGraphApi
            @GraphPeers(Payments.class)
            public interface %s extends Machine<Object, Thread.State, java.time.DayOfWeek> {}
            """.formatted(packageName, name);
    }

    /**
     * The sources of a producer whose machine {@code pay.Payments} passes {@code Payment.Status} and
     * {@code Payment.Step} to {@code Machine}, with {@code payment} the body of {@code pay.Payment}, which declares
     * them.
     */
    private static Map<String, String> nestedProducer(String payment) {
        return Map.of(
                "pay.Payment", "package pay;\n" + payment,
                "pay.Payments", """
                    package pay;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi
                    public interface Payments extends Machine<Payment, Payment.Status, Payment.Step> {}
                    """);
    }

    /**
     * The producer's sources with {@code pay.Payments} extending {@code supertype}, a use of the generic
     * {@code pay.Base} that extends {@code Machine} over its own type parameters.
     */
    private static Map<String, String> based(String supertype) {
        Map<String, String> sources = new LinkedHashMap<>(producer());
        sources.put("pay.Base", """
            package pay;
            import io.github.graphmaquina.api.Machine;
            public interface Base<E, S extends Enum<S>, T extends Enum<T>> extends Machine<E, S, T> {}
            """);
        sources.put("pay.Payments", """
            package pay;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            @GenerateGraphApi
            @SuppressWarnings("rawtypes")
            public interface Payments extends %s {}
            """.formatted(supertype));
        return sources;
    }

    /** The producer's sources, which declare the machine {@link #PAYMENTS} describes. */
    private static Map<String, String> producer() {
        return Map.of(
                "pay.Payment", "package pay;\npublic final class Payment {}\n",
                "pay.PaymentStatus", "package pay;\npublic enum PaymentStatus { PENDING, CAPTURED, DECLINED }\n",
                "pay.PaymentTransition", "package pay;\npublic enum PaymentTransition { CAPTURE, DECLINE }\n",
                "pay.Payments", """
                    package pay;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    @GenerateGraphApi
                    public interface Payments extends Machine<Payment, PaymentStatus, PaymentTransition> {}
                    """);
    }
}
