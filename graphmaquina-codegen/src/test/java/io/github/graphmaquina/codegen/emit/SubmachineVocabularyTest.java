package io.github.graphmaquina.codegen.emit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.OtherPackages;
import io.github.graphmaquina.codegen.fixture.Requests;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.Bootstrap;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.codegen.source.SourceFiles.JavacCode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the sub-machine annotations the vocabulary of an ordered pair declares: their exact shape, with the
 * owner's states in {@code state}, the peer's states in {@code Exit.on} and the owner's identifiers in
 * {@code Exit.transition}; a repeated {@code Submachine} gathered into its container; and a constant of the wrong
 * side, or an {@code Exit} written outside a {@code Submachine}, refused by javac itself.
 */
class SubmachineVocabularyTest {

    @TempDir
    Path directory;

    private static final Map<TypeName, String> ORIGINALS = originals();

    private static Map<TypeName, String> originals() {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        putOrderAndPaymentEnums(sources);
        putOrderAndPaymentEntities(sources);
        putLookupsAndMachines(sources);
        return Map.copyOf(sources);
    }

    private static void putOrderAndPaymentEnums(Map<TypeName, String> sources) {
        sources.put(new TypeName("fx.OrderStatus"), """
            package fx;
            /** Fixture type for the sub-machine vocabulary compilation. */
            public enum OrderStatus { PLACED, PAYING, PAID, CANCELLED }
            """);
        sources.put(Fx.ORDER_TRANSITION, """
            package fx;
            /** Fixture type for the sub-machine vocabulary compilation. */
            public enum OrderTransition { PAY, PAID, PAYMENT_DECLINED, CANCEL }
            """);
        sources.put(new TypeName("fx.PaymentStatus"), """
            package fx;
            /** Fixture type for the sub-machine vocabulary compilation. */
            public enum PaymentStatus { AUTHORIZING, CAPTURED, DECLINED }
            """);
        sources.put(new TypeName("fx.PaymentTransition"), """
            package fx;
            /** Fixture type for the sub-machine vocabulary compilation. */
            public enum PaymentTransition { CAPTURE, DECLINE }
            """);
    }

    private static void putOrderAndPaymentEntities(Map<TypeName, String> sources) {
        sources.put(Fx.ORDER, """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            import java.util.Optional;
            /** Fixture type for the sub-machine vocabulary compilation. */
            public class Order {
                @GraphProperty
                private OrderStatus status;
                @GraphProperty
                private Optional<Payment> payment = Optional.empty();
                public OrderStatus status() { return status; }
                public Optional<Payment> payment() { return payment; }
            }
            """);
        sources.put(Fx.PAYMENT, """
            package fx;
            import io.github.graphmaquina.annotation.GraphProperty;
            import java.util.Optional;
            /** Fixture type for the sub-machine vocabulary compilation. */
            public class Payment {
                @GraphProperty
                private Optional<Order> order = Optional.empty();
                public Optional<Order> order() { return order; }
            }
            """);
    }

    private static void putLookupsAndMachines(Map<TypeName, String> sources) {
        sources.put(Fx.ORDER_LOOKUPS, """
            package fx;
            import io.github.graphmaquina.annotation.GraphLookup;
            import java.util.Optional;
            /** Fixture type for the sub-machine vocabulary compilation. */
            public class OrderLookups {
                @GraphLookup
                public static Optional<Order> orderPaying(Payment payment) { return Optional.empty(); }
            }
            """);
        sources.put(Fx.ORDERS, """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.annotation.GraphPeers;
            import io.github.graphmaquina.api.Machine;
            /** Fixture type for the sub-machine vocabulary compilation. */
            @GenerateGraphApi
            @GraphPeers(Payments.class)
            public interface Orders extends Machine<Order, OrderStatus, OrderTransition> {}
            """);
        sources.put(new TypeName("fx.Payments"), """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            /** Fixture type for the sub-machine vocabulary compilation. */
            @GenerateGraphApi
            public interface Payments extends Machine<Payment, PaymentStatus, PaymentTransition> {}
            """);
    }

    /** The three sub-machine annotations, exactly as the vocabulary of the pair declares them after its watch. */
    private static final String SUBMACHINE_ANNOTATIONS = """

                /**
                 * One sub-machine of {@link fx.Orders}: the state of {@link fx.Orders} that holds a {@link fx.Payments},
                 * how to reach the child from the parent and back, and the transition of {@link fx.Orders}
                 * each terminal state of the child selects.
                 */
                @io.github.graphmaquina.annotation.internal.GeneratedVocabulary(machine = fx.Orders.class, \
            peer = fx.Payments.class, value = io.github.graphmaquina.annotation.internal.VocabularyKind.SUBMACHINE)
                @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE)
                @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS)
                @java.lang.annotation.Repeatable(OrdersPayments.Submachines.class)
                public @interface Submachine {
                    /** {@return the state of the parent that holds the child} */
                    fx.OrderStatus state();
                    /** {@return the property of the parent that reads the child, at most one; none by default} */
                    java.lang.Class<? extends io.github.graphmaquina.symbol.PropertySymbol>[] child() default {};
                    /** {@return the property of the child that reads the parent, at most one; none by default} */
                    java.lang.Class<? extends io.github.graphmaquina.symbol.PropertySymbol>[] parent() default {};
                    /** {@return the lookup that finds the parent of a child, at most one; none by default} */
                    java.lang.Class<? extends io.github.graphmaquina.symbol.LookupSymbol>[] parentLookup() default {};
                    /** {@return the exits, one per terminal state of the child} */
                    OrdersPayments.Exit[] exits();
                }

                /**
                 * Holds the repeated {@link OrdersPayments.Submachine} declarations of {@link fx.Orders} over {@link fx.Payments}.
                 */
                @io.github.graphmaquina.annotation.internal.GeneratedVocabulary(machine = fx.Orders.class, \
            peer = fx.Payments.class, value = io.github.graphmaquina.annotation.internal.VocabularyKind.SUBMACHINES)
                @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE)
                @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS)
                public @interface Submachines {
                    /** {@return the repeated declarations} */
                    OrdersPayments.Submachine[] value();
                }

                /**
                 * One exit in the {@code exits} of a {@link OrdersPayments.Submachine}: a terminal state of {@link fx.Payments}
                 * and the transition of {@link fx.Orders} it selects.
                 */
                @io.github.graphmaquina.annotation.internal.GeneratedVocabulary(machine = fx.Orders.class, \
            peer = fx.Payments.class, value = io.github.graphmaquina.annotation.internal.VocabularyKind.EXIT)
                @java.lang.annotation.Target({})
                @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS)
                public @interface Exit {
                    /** {@return the terminal state of the child} */
                    fx.PaymentStatus on();
                    /** {@return the transition of the parent that state selects} */
                    fx.OrderTransition transition();
                }
            }
            """;

    /**
     * Repeats {@code Submachine} on one type, as two bound states would, and fills every optional element in one
     * declaration or the other.
     */
    private static final Map<TypeName, String> USAGE = Map.of(new TypeName("use.SubmachineUsage"), """
        package use;
        /** Fixture type for the sub-machine vocabulary compilation. */
        @fx.OrdersPayments.Submachine(state = fx.OrderStatus.PAYING,
                child = fx.OrderRefs.Payment.class,
                parentLookup = fx.OrderLookupsRefs.OrderPaying.class,
                exits = {
                    @fx.OrdersPayments.Exit(on = fx.PaymentStatus.CAPTURED, transition = fx.OrderTransition.PAID),
                    @fx.OrdersPayments.Exit(on = fx.PaymentStatus.DECLINED,
                            transition = fx.OrderTransition.PAYMENT_DECLINED)
                })
        @fx.OrdersPayments.Submachine(state = fx.OrderStatus.PLACED,
                child = fx.OrderRefs.Payment.class,
                parent = fx.PaymentRefs.Order.class,
                exits = @fx.OrdersPayments.Exit(on = fx.PaymentStatus.CAPTURED, transition = fx.OrderTransition.PAY))
        public interface SubmachineUsage {}
        """);

    @Test
    void emitsTheSubmachineAnnotationsOfThePairAndTheyCompile() {
        List<GeneratedSource> emitted = ApiEmitter.emit(model(), Requests.COMPILATION);

        String pair = content(emitted, new TypeName("fx.OrdersPayments"));
        assertTrue(pair.endsWith(SUBMACHINE_ANNOTATIONS), pair);
        assertTrue(pair.indexOf("public @interface When {") < pair.indexOf("public @interface Submachine {"), pair);

        SourceFiles.Compilation compilation = compile(emitted, USAGE);
        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        assertEquals(List.of(), compilation.messages());
    }

    /**
     * {@code state} is a state of the parent, {@code on} a state of the child and {@code transition} an identifier
     * of the parent, so a constant of the other side is a javac type error in each of the three.
     */
    @Test
    void leavesAConstantOfTheWrongSideToJavac() {
        List<GeneratedSource> emitted = ApiEmitter.emit(model(), Requests.COMPILATION);
        SourceFiles.Compilation correct =
                compile(emitted, usage(Constant.PAYING, Constant.CAPTURED, Constant.PAID));
        assertTrue(correct.success(), () -> String.valueOf(correct.messages()));

        for (Map<TypeName, String> wrong : List.of(
                usage(Constant.AUTHORIZING, Constant.CAPTURED, Constant.PAID),
                usage(Constant.PAYING, Constant.PAID_STATUS, Constant.PAID),
                usage(Constant.PAYING, Constant.CAPTURED, Constant.CAPTURE))) {
            SourceFiles.Compilation compilation = compile(emitted, wrong);
            assertFalse(compilation.success(), wrong::toString);
            assertTrue(compilation.codes().stream().allMatch(JavacCode::isError),
                    () -> String.valueOf(compilation.codes()));
        }
    }

    /** The constants the declarations of a sub-machine are tried with, each as a source names it. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    private enum Constant {

        /** A state of the parent. */
        PAYING("fx.OrderStatus.PAYING"),
        /** Another state of the parent. */
        PAID_STATUS("fx.OrderStatus.PAID"),
        /** An identifier of the parent. */
        PAID("fx.OrderTransition.PAID"),
        /** A state of the child. */
        AUTHORIZING("fx.PaymentStatus.AUTHORIZING"),
        /** Another state of the child. */
        CAPTURED("fx.PaymentStatus.CAPTURED"),
        /** An identifier of the child. */
        CAPTURE("fx.PaymentTransition.CAPTURE");

        private final String text;
    }

    /** A sub-machine of {@code state} whose one exit takes {@code transition} when the child is {@code on}. */
    private static Map<TypeName, String> usage(Constant state, Constant on, Constant transition) {
        return Map.of(OtherPackages.TYPED_USAGE, """
            package use;
            /** Fixture type for the sub-machine vocabulary compilation. */
            @fx.OrdersPayments.Submachine(state = %s,
                    exits = @fx.OrdersPayments.Exit(on = %s, transition = %s))
            public interface TypedUsage {}
            """.formatted(state.text, on.text, transition.text));
    }

    /** An exit has no target of its own: it is written inside the {@code exits} of a {@code Submachine} only. */
    @Test
    void refusesAnExitWrittenOutsideASubmachine() {
        List<GeneratedSource> emitted = ApiEmitter.emit(model(), Requests.COMPILATION);

        SourceFiles.Compilation compilation = compile(emitted, Map.of(new TypeName("use.LooseExit"), """
            package use;
            /** Fixture type for the sub-machine vocabulary compilation. */
            @fx.OrdersPayments.Exit(on = fx.PaymentStatus.CAPTURED, transition = fx.OrderTransition.PAID)
            public interface LooseExit {}
            """));

        assertFalse(compilation.success(), () -> String.valueOf(compilation.messages()));
        assertEquals(List.of(JavacCode.ANNOTATION_NOT_APPLICABLE), compilation.codes());
    }

    private GenerationModel model() {
        Path sources = Folder.SOURCES.in(directory);
        SourceFiles.write(sources, ORIGINALS);
        return Bootstrap.inspect(Requests.of(directory, sources, Requests.COMPILATION));
    }

    private SourceFiles.Compilation compile(List<GeneratedSource> emitted, Map<TypeName, String> usage) {
        List<Path> files = new ArrayList<>(SourceFiles.write(Folder.SOURCES.in(directory), ORIGINALS));
        files.addAll(SourceFiles.write(Folder.USAGE.in(directory), usage));
        files.addAll(write(Folder.GENERATED.in(directory), emitted));
        return SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));
    }

    private static List<Path> write(Path root, List<GeneratedSource> emitted) {
        List<Path> written = new ArrayList<>();
        for (GeneratedSource source : emitted) {
            Path file = SourceFiles.source(root, source.qualifiedName());
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, source.content(), StandardCharsets.UTF_8);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            written.add(file);
        }
        return written;
    }

    private static String content(List<GeneratedSource> emitted, TypeName type) {
        return emitted.stream().filter((GeneratedSource source) -> source.qualifiedName().equals(type)).findFirst()
                .orElseThrow().content();
    }
}
