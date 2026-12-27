package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.internal.JavaSyntax;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.name.GuardName;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * {@code @GraphGuard(propagates = ...)} reaches the generated graph: the companion declares the guard with the types
 * it propagates, in their order, a guard of a jar keeps them, since javac reads the marker from its class file, and a
 * type that {@code failsOn} may not list either is refused as {@code SG302} where the edge names the guard.
 */
class GuardPropagatesProcessorTest {

    private static final TypeName KYC_UNAVAILABLE = new TypeName("fx.KycUnavailable");
    private static final TypeName KYC = new TypeName("fx.Kyc");

    private static final String UNAVAILABLE = """
            package fx;
            public final class KycUnavailable extends RuntimeException {
                public KycUnavailable(String message) { super(message); }
            }
            """;

    private static final FacadeMembers MEMBERS = new FacadeMembers("""
                @DocsGraph.Transition(id = SUBMIT, from = DRAFT, to = REVIEW, guards = KycRefs.KycReady.class)
                Outcome<Doc, DocStatus, DocTransition> submit(Doc doc);
                @DocsGraph.Transition(id = PUBLISH, from = REVIEW, to = PUBLISHED)
                Outcome<Doc, DocStatus, DocTransition> publish(Doc doc);
            """);

    /** The guard host, whose marker declares that the guard propagates {@code types}, or nothing when it is empty. */
    private static String kyc(List<TypeName> types) {
        String classes = types.stream().map(JavaSyntax::renderClassLiteral).collect(Collectors.joining(", "));
        String element = switch (types.size()) {
            case 0 -> "";
            case 1 -> "(propagates = " + classes + ")";
            default -> "(propagates = {" + classes + "})";
        };
        return """
            package fx;
            import io.github.graphmaquina.annotation.GraphGuard;
            import io.github.graphmaquina.api.GuardContext;
            import io.github.graphmaquina.api.GuardResult;
            public final class Kyc {
                private Kyc() { }
                @GraphGuard%s
                public static GuardResult kycReady(GuardContext<Doc, DocStatus, DocTransition> context) {
                    throw new KycUnavailable("kyc unavailable");
                }
            }
            """.formatted(element);
    }

    private static Map<TypeName, String> sources(List<TypeName> propagated) {
        Map<TypeName, String> sources = TypedFixtures.graph(TypedFixtures.REVIEW_CYCLE_HEADER, MEMBERS);
        sources.put(KYC_UNAVAILABLE, UNAVAILABLE);
        sources.put(KYC, kyc(propagated));
        sources.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);
        return sources;
    }

    /** The {@code .guard(new GuardName("kycReady"), ...)} declaration the companion of {@code result} writes. */
    private static String declaration(Compilation.Result result) {
        return result.generated(FxTypes.DOCS_RUNTIME).lines()
                .filter((String line) -> line.contains(".guard(new GuardName(\"kycReady\")")).findFirst().orElseThrow();
    }

    @Test
    void theCompanionDeclaresTheGuardWithItsTypes() {
        Compilation.Result result = Compilation.compileTyped(
                sources(List.of(KYC_UNAVAILABLE, TypeName.of(UncheckedIOException.class))));

        assertTrue(result.success(), result.describe());
        String declaration = declaration(result);
        assertTrue(declaration.contains("KycUnavailable.class, java.io.UncheckedIOException.class"), declaration);
    }

    @Test
    void aGuardThatPropagatesNothingDeclaresNoTypes() {
        Compilation.Result result = Compilation.compileTyped(sources(List.of()));

        assertTrue(result.success(), result.describe());
        String declaration = declaration(result);
        assertFalse(declaration.contains("KycUnavailable"), declaration);
    }

    @Test
    void aGuardOfAJarKeepsItsTypes() throws Exception {
        Map<TypeName, String> producer = TypedFixtures.domain();
        producer.put(KYC_UNAVAILABLE, UNAVAILABLE);
        producer.put(KYC, kyc(List.of(KYC_UNAVAILABLE)));
        Path jar = PublishedJars.publish(producer, Compilation.temporaryDirectory().resolve("kyc.jar"),
                UnaryOperator.identity());
        Map<TypeName, String> consumer = new LinkedHashMap<>();
        consumer.put(FxTypes.DOCS, TypedFixtures.docs(TypedFixtures.REVIEW_CYCLE_HEADER, MEMBERS));
        consumer.put(FxTypes.LIBRARY, Fixtures.DOCS_LIBRARY);

        Compilation.Result result = Compilation.compileTyped(consumer, List.of(jar));

        assertTrue(result.success(), result.describe());
        assertTrue(declaration(result).contains("KycUnavailable.class"), declaration(result));
    }

    @Test
    void aForbiddenTypeIsSg302() {
        Compilation.Result result = Compilation.compileTyped(sources(List.of(TypeName.of(RuntimeException.class))));

        assertFalse(result.success(), result.describe());
        assertEquals(1, result.countError(DiagnosticCode.SG302), result.describe());
        assertTrue(result.errors().stream().anyMatch((String error) ->
                error.contains("the guard kycReady propagates java.lang.RuntimeException, which it may not; only"
                        + " throwable types foreign to the library, and never Throwable, Exception, RuntimeException,"
                        + " an Error or a CancellationException, which are never domain failures, nor"
                        + " CompletionException or ExecutionException, which are unwrapped before matching: declare the"
                        + " type of their cause")), result.describe());
    }
}
