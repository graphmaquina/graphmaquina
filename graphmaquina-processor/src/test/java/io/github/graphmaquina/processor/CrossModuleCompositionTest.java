package io.github.graphmaquina.processor;

import static io.github.graphmaquina.processor.FixtureSources.replaced;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.error.InvalidGraphException;
import java.lang.reflect.InvocationTargetException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The two reference scenarios of {@link CrossModuleSources}, run end to end with the producer and the consumer
 * compiled apart, the consumer seeing only what the producer's build published: a booking whose deposit, a payment of
 * the producer, is captured leaves for {@code CONFIRMED}, and a paid order ships once the last of its items, items of
 * the producer, is packed. The checks of a binding hold against the child of a jar, at build time and, for a child jar
 * other than the one the consumer compiled against, when the set is built; an exit without an edge from the bound
 * state, a binding on a terminal state, an operation that requests an exit of the child from the bound state and a
 * watch rule without an edge from the watched state are reported as they are within one compilation. Of the checks of
 * a binding, only a composition cycle, {@code SG805}, is left out, because it cannot cross a jar: a producer cannot
 * name a machine of its consumer, so no child of a jar contains its parent again.
 */
class CrossModuleCompositionTest {

    private static final TypeName DESK = new TypeName("desk.Desk");
    private static final TypeName STORE = new TypeName("app.Store");
    private static final TypeName STORE_RUNTIME = new TypeName("app.StoreRuntime");
    private static final TypeName BOOKINGS = new TypeName("book.Bookings");

    /**
     * What {@code app.Scenario.run()} reports: the booking and its deposit once the deposit is captured, then the order
     * after its first item is packed and after its last.
     */
    private static final String BOTH_SCENARIOS = "CONFIRMED CAPTURED / PAID SHIPPED";

    private static final TypeName SCENARIO = new TypeName("app.Scenario");

    /** The exit of the booking's binding that a declined deposit takes. */
    private static final String DECLINED_EXIT =
            "@BookingsPayments.Exit(on = PaymentStatus.DECLINED, transition = DEPOSIT_DECLINED)";

    /** What the build reports for an exit on {@code PENDING} in place of the one on {@code DECLINED}. */
    static final List<String> EXITS_BESIDE_THE_TERMINALS = List.of(
            "[" + DiagnosticCode.SG801 + "] Bookings.DEPOSIT: the terminal DECLINED of Payments has no exit",
            "[" + DiagnosticCode.SG801 + "] Bookings.DEPOSIT: the exit on PENDING names no terminal of Payments");

    /** What the build reports for an exit whose identifier has no edge from {@code DEPOSIT}. */
    static final List<String> EXIT_WITHOUT_AN_EDGE = List.of("[" + DiagnosticCode.SG802
            + "] Bookings.DEPOSIT: the exit on DECLINED names DEPOSIT_DECLINED, which has no edge from DEPOSIT");

    /** What the build reports for the third module's set without the payments. */
    static final List<String> SET_WITHOUT_THE_CHILD = List.of("[" + DiagnosticCode.SG806
            + "] the sub-machine of Bookings.DEPOSIT is Payments, which is not in Desk");

    /** The problems of the graph the set's builder refuses when the payments have a terminal state more at run time. */
    static final List<String> CHILD_WITH_ANOTHER_TERMINAL = List.of("[" + DiagnosticCode.SG801
            + "] Booking/BookingStatus.DEPOSIT: the terminal VOIDED of Payment/PaymentStatus has no exit");

    /** What the build reports for the booking's binding declared on {@code CONFIRMED}, a terminal state. */
    private static final List<String> BINDING_ON_A_TERMINAL = List.of(
            "[" + DiagnosticCode.SG802 + "] Bookings.CONFIRMED: the exit on CAPTURED names DEPOSIT_PAID, which has no"
                    + " edge from CONFIRMED",
            "[" + DiagnosticCode.SG802 + "] Bookings.CONFIRMED: the exit on DECLINED names DEPOSIT_DECLINED, which"
                    + " has no edge from CONFIRMED",
            "[" + DiagnosticCode.SG803 + "] Bookings.CONFIRMED is terminal and cannot hold a sub-machine");

    /** What the build reports for an operation of the bookings that requests {@code DEPOSIT_PAID}, an exit. */
    private static final List<String> EXIT_AS_AN_OPERATION = List.of("[" + DiagnosticCode.SG804
            + "] Bookings.DEPOSIT: DEPOSIT_PAID is an exit of its sub-machine and cannot be the operation confirm");

    /** What the build reports for a rule of the watch of the orders' {@code PAID} that executes {@code PAY}. */
    private static final List<String> RULE_WITHOUT_AN_EDGE = List.of("[" + DiagnosticCode.SG401
            + "] the watch of PAID executes PAY, but no such transition leaves PAID");

    /** The messages the page on composing machines across modules shows, one text block each, in its order. */
    static final List<List<String>> PAGE_MESSAGES = List.of(EXITS_BESIDE_THE_TERMINALS, EXIT_WITHOUT_AN_EDGE,
            SET_WITHOUT_THE_CHILD, CHILD_WITH_ANOTHER_TERMINAL);

    @TempDir
    Path directory;

    @Test
    void bothScenariosRunAcrossJars() throws Exception {
        Path jar = producerJar();

        assertEquals(BOTH_SCENARIOS, run(compiled(CrossModuleSources.consumer(), List.of(jar)), List.of(jar),
                SCENARIO));
    }

    /** A project dependency of a multi-project build reaches the consumer as its directory of classes. */
    @Test
    void bothScenariosRunAcrossADirectoryOfClasses() throws Exception {
        Path classes = PublishedJars.classes(CrossModuleSources.producer(), List.of());
        assertTrue(Files.isRegularFile(classes.resolve(PublishedJars.PUBLISHED)), classes.toString());

        assertEquals(BOTH_SCENARIOS, run(compiled(CrossModuleSources.consumer(), List.of(classes)), List.of(classes),
                SCENARIO));
    }

    /** {@code pay.jar} holds the payments, {@code book.jar} the bookings compiled against it, and a third module both. */
    @Test
    void aThirdModuleSetHoldsAParentAndAChildFromTwoJars() throws Exception {
        List<Path> jars = bookAndPayJars();

        assertEquals("CONFIRMED CAPTURED", run(compiled(SourceTree.THIRD_MODULE.sources(), jars), jars,
                new TypeName("desk.DeskScenario")));
    }

    @Test
    void aThirdModuleSetWithoutTheChildIsRefused() throws Exception {
        String set = SourceTree.THIRD_MODULE.sources().get(DESK);
        Map<TypeName, String> sources = Map.of(DESK, replaced(set, "\n\n    Payments payments();\n", "\n"));

        Compilation.Result result = Compilation.compilePrepared(Compilation.prepare(sources, bookAndPayJars()));

        assertEquals(SET_WITHOUT_THE_CHILD, result.errors(), result.describe());
    }

    /**
     * The reason enum of the watched items stands in a jar of its own, as a module of the producer that the producer
     * does not expose to its consumers leaves it. The consumer compiles without that jar, since a watch names no
     * reason of its peer: javac warns that it does not know the constant the items' annotations hold, which only a
     * build that fails on warnings refuses. The watch then ships the order.
     */
    @Test
    void aWatchedMachineWhoseReasonEnumIsNotOnTheClassPathStillCompiles() throws Exception {
        assertCompilesWithoutTheReasons(new TypeName("stock.ItemRefusal"));
    }

    /** So does a consumer that binds a machine as a sub-machine: capturing the deposit confirms the booking. */
    @Test
    void aSubMachineWhoseReasonEnumIsNotOnTheClassPathStillCompiles() throws Exception {
        assertCompilesWithoutTheReasons(new TypeName("pay.PaymentRefusal"));
    }

    /** The consumer's set without the producer's items, which its orders watch; the scenario is left out. */
    @Test
    void aSetWithoutThePeersOfAWatchIsRefused() throws Exception {
        Path jar = producerJar();
        Map<TypeName, String> sources = CrossModuleSources.consumer();
        sources.remove(SCENARIO);
        sources.put(STORE, replaced(sources.get(STORE), "\n    Items items();\n", "\n"));

        Compilation.Result result = Compilation.compilePrepared(Compilation.prepare(sources, List.of(jar)));

        assertEquals(List.of("[" + DiagnosticCode.SG510
                + "] the watch of Orders.PAID points to Items, which is not in Store"), result.errors(),
                result.describe());
    }

    /**
     * The consumer compiled against the producer's jar runs with a rebuilt jar whose payments have one more terminal
     * state, {@code VOIDED}, in place of the one it compiled against, which the loader does not hold: the companion of
     * the bookings binds them with two exits, and the set's generated builder, which builds every graph of the set,
     * refuses the third terminal state before any call.
     */
    @Test
    void aChildJarWithOtherTerminalsIsRefusedWhenTheSetIsBuilt() throws Exception {
        Path compiledAgainst = producerJar();
        Path rebuilt = rebuiltProducerJar();
        Path consumer = compiled(CrossModuleSources.consumer(), List.of(compiledAgainst));

        try (URLClassLoader loader = loader(consumer, List.of(rebuilt))) {
            assertEquals(4, loader.loadClass(PayTypes.PAYMENT_STATUS.value()).getEnumConstants().length);
            InvocationTargetException failure =
                    assertThrows(InvocationTargetException.class, () -> invoke(loader, SCENARIO));
            InvalidGraphException refused = assertInstanceOf(InvalidGraphException.class, failure.getCause());
            assertEquals(CHILD_WITH_ANOTHER_TERMINAL, refused.problems().stream()
                    .map((InvalidGraphException.Problem problem) -> "[" + problem.code() + "] " + problem.message())
                    .toList());
            assertTrue(Arrays.stream(refused.getStackTrace()).anyMatch((StackTraceElement frame) ->
                    frame.getClassName().equals(STORE_RUNTIME.value())
                            && frame.getMethodName().equals(CompanionMembers.BUILDER.value())));
        }
    }

    /** The exits of the consumer's binding are checked against the terminal states the child's jar declares. */
    @Test
    void exitsAreCheckedAgainstTheTerminalsOfTheChildJar() throws Exception {
        Path jar = producerJar();
        Map<TypeName, String> sources = CrossModuleSources.consumer();
        sources.put(BOOKINGS, replaced(sources.get(BOOKINGS), DECLINED_EXIT,
                DECLINED_EXIT.replace("DECLINED,", "PENDING,")));

        Compilation.Result result = Compilation.compilePrepared(Compilation.prepare(sources, List.of(jar)));

        assertEquals(EXITS_BESIDE_THE_TERMINALS, result.errors(), result.describe());
    }

    /**
     * The consumer rebuilt against the payments with a terminal state more, {@code VOIDED}, is refused until its
     * binding declares an exit for that state.
     */
    @Test
    void aConsumerRebuiltAgainstAChildWithAnotherTerminalNeedsItsExit() throws Exception {
        Path rebuilt = rebuiltProducerJar();

        Compilation.Result result =
                Compilation.compilePrepared(Compilation.prepare(CrossModuleSources.consumer(), List.of(rebuilt)));

        assertEquals(List.of("[" + DiagnosticCode.SG801 + "] Bookings.DEPOSIT: the terminal VOIDED of Payments has no"
                + " exit"), result.errors(), result.describe());
    }

    /**
     * An exit whose identifier has no edge from the bound state is reported against the child of a jar as it is when
     * the child is compiled with its parent.
     */
    @Test
    void anExitWithoutAnEdgeFromTheBoundStateIsReportedAsWithinOneCompilation() throws Exception {
        Map<TypeName, String> sources = CrossModuleSources.consumer();
        sources.put(BOOKINGS, replaced(sources.get(BOOKINGS),
                "@BookingsGraph.Transition(id = DEPOSIT_DECLINED, from = DEPOSIT, to = CANCELLED)",
                "@BookingsGraph.Transition(id = DEPOSIT_DECLINED, from = REQUESTED, to = CANCELLED)"));

        assertReportedAsWithinOneCompilation(sources, EXIT_WITHOUT_AN_EDGE);
    }

    /**
     * A binding on a terminal state of the parent is reported against the child of a jar as it is when the child is
     * compiled with its parent, and so are its exits, which have no edge from that state.
     */
    @Test
    void aSubMachineOnATerminalStateIsReportedAsWithinOneCompilation() throws Exception {
        Map<TypeName, String> sources = CrossModuleSources.consumer();
        sources.put(BOOKINGS, replaced(sources.get(BOOKINGS), "    state = DEPOSIT,\n    child",
                "    state = CONFIRMED,\n    child"));

        assertReportedAsWithinOneCompilation(sources, BINDING_ON_A_TERMINAL);
    }

    /**
     * An operation that requests from the bound state a transition the binding takes as an exit is reported against
     * the child of a jar as it is when the child is compiled with its parent: the edge {@code DEPOSIT_PAID} from
     * {@code DEPOSIT}, which the facade declared on itself, moves onto a new operation {@code confirm}, and no action
     * binding is needed.
     */
    @Test
    void anOperationOnAnExitOfTheChildIsReportedAsWithinOneCompilation() throws Exception {
        String edge = "@BookingsGraph.Transition(id = DEPOSIT_PAID, from = DEPOSIT, to = CONFIRMED)";
        Map<TypeName, String> sources = CrossModuleSources.consumer();
        String bookings = replaced(sources.get(BOOKINGS), edge + "\n", "");
        sources.put(BOOKINGS, replaced(bookings, FacadeTexts.BOOK_LINE, FacadeTexts.BOOK_LINE + "\n    " + edge
                + "\n    Outcome<Booking, BookingStatus, BookingTransition> confirm(Booking booking);\n"));

        assertReportedAsWithinOneCompilation(sources, EXIT_AS_AN_OPERATION);
    }

    /**
     * A watch rule whose transition has no edge from the watched state is reported against the peer of a jar as it
     * is when the peer is compiled with its owner.
     */
    @Test
    void aWatchRuleWithoutAnEdgeFromTheWatchedStateIsReportedAsWithinOneCompilation() throws Exception {
        Map<TypeName, String> sources = CrossModuleSources.consumer();
        sources.put(ShopTypes.ORDERS, replaced(sources.get(ShopTypes.ORDERS),
                "allIn = ItemStatus.PACKED, transition = SHIP",
                "allIn = ItemStatus.PACKED, transition = PAY"));

        assertReportedAsWithinOneCompilation(sources, RULE_WITHOUT_AN_EDGE);
    }

    /**
     * A watch whose peer's entity already returns the owner, because both modules share the domain, follows that
     * property across the jar: the shop of {@code src/test/resources/watch-owner} split in two, the items, the item
     * and the order in the producer's jar, and the orders, which find an item's order through {@code Item.order()},
     * in the consumer.
     */
    @Test
    void aWatchFindsItsOwnerThroughAPropertyOfADomainBothModulesShare() throws Exception {
        Map<TypeName, String> producer = new LinkedHashMap<>();
        Map<TypeName, String> consumer = new LinkedHashMap<>();
        List<TypeName> domain = List.of(new TypeName("shop.Item"), new TypeName("shop.Items"),
                new TypeName("shop.ItemStatus"), new TypeName("shop.ItemTransition"),
                new TypeName("shop.ItemRefusal"), ShopTypes.ORDER, ShopTypes.ORDER_STATUS);
        FixtureSources.watchOwner().forEach((TypeName type, String source) ->
                (domain.contains(type) ? producer : consumer).put(type, source));
        consumer.put(ShopTypes.ORDERS, replaced(consumer.get(ShopTypes.ORDERS),
                FixtureSources.OWNER_LOOKUP, FixtureSources.OWNER));
        consumer.put(ShopTypes.SCENARIO, replaced(consumer.get(ShopTypes.SCENARIO),
                FixtureSources.HOSTS, ""));
        Path jar = published(producer, Path.of("shop.jar"));

        assertEquals(FixtureSources.SHIPPED_WITH_THE_SECOND,
                run(compiled(consumer, List.of(jar)), List.of(jar), ShopTypes.SCENARIO));
    }

    /**
     * Asserts that the build reports {@code expected} for {@code sources}, consumer sources compiled against the
     * producer's jar, and the same when they are compiled with the producer's sources in one compilation.
     */
    private void assertReportedAsWithinOneCompilation(Map<TypeName, String> sources, List<String> expected)
            throws Exception {
        Path jar = producerJar();
        Map<TypeName, String> together = new LinkedHashMap<>(CrossModuleSources.producer());
        together.putAll(sources);

        Compilation.Result acrossJars = Compilation.compilePrepared(Compilation.prepare(sources, List.of(jar)));
        Compilation.Result within = Compilation.compileTyped(together);

        assertEquals(expected, acrossJars.errors(), acrossJars.describe());
        assertEquals(within.errors(), acrossJars.errors(), within.describe());
    }

    /**
     * Asserts that the consumer compiles against the producer's jar without the enum {@code reasons}, a jar of its own
     * that javac warns about, and that both scenarios run once that jar is there; with {@code -Werror} the
     * compilation fails for those warnings and for nothing else.
     */
    private void assertCompilesWithoutTheReasons(TypeName reasons) throws Exception {
        Path jar = producerJar();
        Path apart = PublishedJars.moved(jar, reasons, directory.resolve("reasons.jar"));
        Compilation.Prepared prepared = Compilation.prepare(CrossModuleSources.consumer(), List.of(jar));

        Compilation.Result result = Compilation.compileAllowingWarnings(prepared);

        assertTrue(result.success(), result.describe());
        assertEquals(List.of(), result.errors(), result.describe());
        assertOnlyUnknownConstantsOf(reasons, result);
        assertEquals(BOTH_SCENARIOS,
                run(prepared.request().classesOutput(), List.of(jar, apart), SCENARIO));

        Compilation.Result strict =
                Compilation.compilePrepared(Compilation.prepare(CrossModuleSources.consumer(), List.of(jar)));
        assertEquals(List.of("warnings found and -Werror specified"), strict.errors(), strict.describe());
        assertOnlyUnknownConstantsOf(reasons, strict);
    }

    /** Every warning of {@code result}, which has one at least, is about a constant of {@code reasons}. */
    private static void assertOnlyUnknownConstantsOf(TypeName reasons, Compilation.Result result) {
        List<String> warnings = result.diagnostics().stream()
                .filter((Diagnostic<? extends JavaFileObject> diagnostic) ->
                        diagnostic.getKind() != Diagnostic.Kind.ERROR)
                .map((Diagnostic<? extends JavaFileObject> diagnostic) -> diagnostic.getMessage(null))
                .toList();
        assertFalse(warnings.isEmpty(), result.describe());
        assertTrue(warnings.stream().allMatch((String warning) ->
                warning.startsWith("unknown enum constant " + reasons + ".")), result.describe());
    }

    /** The producer's jar of the payments alone, then the consumer's jar of the bookings, compiled against it. */
    private List<Path> bookAndPayJars() throws Exception {
        Path pay = published(only(CrossModuleSources.producer(), new PackageName("pay")), Path.of("pay.jar"));
        Path book = PublishedJars.publish(only(CrossModuleSources.consumer(), new PackageName("book")), List.of(pay),
                directory.resolve("book.jar"), UnaryOperator.identity());
        return List.of(pay, book);
    }

    /**
     * The producer rebuilt with one more terminal state of the payments, {@code VOIDED}, which a payment reaches from
     * {@code PENDING}.
     */
    private static Map<TypeName, String> withVoidedPayments(Map<TypeName, String> producer) {
        Map<TypeName, String> rebuilt = new LinkedHashMap<>(producer);
        rebuilt.put(PayTypes.PAYMENT_STATUS, replaced(producer.get(PayTypes.PAYMENT_STATUS), "    DECLINED\n",
                "    DECLINED,\n    VOIDED\n"));
        rebuilt.put(PayTypes.PAYMENT_TRANSITION, replaced(producer.get(PayTypes.PAYMENT_TRANSITION), "    DECLINE\n",
                "    DECLINE,\n    VOID\n"));
        String payments = replaced(producer.get(PayTypes.PAYMENTS), "terminals = {CAPTURED, DECLINED},",
                "terminals = {CAPTURED, DECLINED, PaymentStatus.VOIDED},");
        rebuilt.put(PayTypes.PAYMENTS, replaced(payments, "public interface Payments",
                "@PaymentsGraph.Transition(id = PaymentTransition.VOID, from = PENDING, to = PaymentStatus.VOIDED)\n"
                + "public interface Payments"));
        return rebuilt;
    }

    /** The sources of {@code sources} whose type is of the package {@code home}. */
    private static Map<TypeName, String> only(Map<TypeName, String> sources, PackageName home) {
        Map<TypeName, String> kept = new LinkedHashMap<>();
        sources.forEach((TypeName type, String source) -> {
            if (type.topLevelPackage().equals(home)) {
                kept.put(type, source);
            }
        });
        return kept;
    }

    /** The producer's jar. */
    private Path producerJar() throws Exception {
        return published(CrossModuleSources.producer(), PublishedJars.PRODUCER);
    }

    /** The jar of the producer rebuilt as {@link #withVoidedPayments} says. */
    private Path rebuiltProducerJar() throws Exception {
        return published(withVoidedPayments(CrossModuleSources.producer()), Path.of("rebuilt.jar"));
    }

    /**
     * {@code sources} compiled on their own into {@code jar}, under the test's directory, which carries the index they
     * published.
     */
    private Path published(Map<TypeName, String> sources, Path jar) throws Exception {
        return PublishedJars.publish(sources, directory.resolve(jar), UnaryOperator.identity());
    }

    /** The class output of {@code sources} compiled over {@code classpath} through the whole lifecycle. */
    private static Path compiled(Map<TypeName, String> sources, List<Path> classpath) {
        Compilation.Prepared prepared = Compilation.prepare(sources, classpath);
        Compilation.Result result = Compilation.compilePrepared(prepared);
        assertTrue(result.success(), result.describe());
        return prepared.request().classesOutput();
    }

    /** What {@code type}'s {@code run()} returns, with {@code classes} and {@code runtime} loaded together. */
    private static Object run(Path classes, List<Path> runtime, TypeName type) throws Exception {
        try (URLClassLoader loader = loader(classes, runtime)) {
            return invoke(loader, type);
        }
    }

    /** A loader of {@code classes} and of the {@code runtime} entries, and of nothing else of either module. */
    private static URLClassLoader loader(Path classes, List<Path> runtime) throws MalformedURLException {
        List<URL> urls = new ArrayList<>();
        urls.add(classes.toUri().toURL());
        for (Path entry : runtime) {
            urls.add(entry.toUri().toURL());
        }
        return new URLClassLoader(urls.toArray(URL[]::new), CrossModuleCompositionTest.class.getClassLoader());
    }

    private static Object invoke(ClassLoader loader, TypeName type) throws Exception {
        return Compilation.run(loader.loadClass(type.value()));
    }

}
