package consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.test.fixtures.TestDomain;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The reason a machine gives is a constant of an enum of reasons: neither a text nor a constant of another enum compiles
 * in its place. Each mistake is compiled in a source of its own, and the same source compiles with such a constant, so
 * the mistake is all that javac refuses.
 */
class StringReasonTest {

    /** A class whose one statement, left open, gives a reason. */
    private static final String SOURCE = """
            package contract;

            import io.github.graphmaquina.api.GuardResult;
            import io.github.graphmaquina.api.RejectionReason;
            import io.github.graphmaquina.dsl.StateGraph;
            import io.github.graphmaquina.internal.EngineReason;
            import io.github.graphmaquina.test.fixtures.Policy;
            import io.github.graphmaquina.test.fixtures.TestDomain;
            import io.github.graphmaquina.test.fixtures.TestDomain.Id;
            import io.github.graphmaquina.test.fixtures.TestDomain.State;
            import java.util.Optional;

            final class Refusing {

                static void refuse() {
                    %s;
                }
            }
            """;

    private static final String CONSTANT = "Policy.PREPARE_FIRST";
    private static final String TEXT = "\"no\"";
    private static final String GUARD = "GuardResult.reject(%s)";

    /** An error of javac by its key, which does not depend on the language it reports in. */
    @RequiredArgsConstructor
    private enum JavacError {

        NO_METHOD_APPLIES("compiler.err.cant.apply.symbols"),
        THE_METHOD_DOES_NOT_APPLY("compiler.err.cant.apply.symbol"),
        INCOMPATIBLE_TYPES("compiler.err.prob.found.req"),
        NO_ACCESS("compiler.err.report.access");

        private final String key;
    }

    /** A statement that takes a reason, what the mistake gives it, and how javac refuses that. */
    @RequiredArgsConstructor
    private enum Mistake {

        TEXT_OF_A_GUARD(GUARD, TEXT, String.class, JavacError.NO_METHOD_APPLIES),
        TEXT_OF_A_POLICY("StateGraph.define(TestDomain.KEY).statePolicy(State.NEW, %s)", TEXT, String.class,
                JavacError.THE_METHOD_DOES_NOT_APPLY),
        TEXT_OF_A_REJECTION("StateGraph.define(TestDomain.KEY).reject(State.NEW, Id.ABANDON, %s)", TEXT, String.class,
                JavacError.THE_METHOD_DOES_NOT_APPLY),
        TEXT_OF_A_RESULT("new GuardResult.Reject(%s, Optional.empty())", TEXT, String.class,
                JavacError.INCOMPATIBLE_TYPES),
        TEXT_AS_A_REASON_OF_THE_LIBRARY("RejectionReason reason = %s", "new EngineReason(\"no\")", String.class,
                JavacError.NO_ACCESS),
        STATE_OF_A_GUARD(GUARD, "State.NEW", TestDomain.State.class, JavacError.NO_METHOD_APPLIES);

        private final String statement;
        private final String given;
        /** The type of the text or of the constant given, which javac names in its error. */
        private final Class<?> type;
        private final JavacError error;
    }

    @ParameterizedTest
    @EnumSource
    void aConstantIsAReasonInTheSameSource(Mistake mistake, @TempDir Path workDir) throws IOException {
        Javac.Compilation compilation = compile(workDir, mistake.statement.formatted(CONSTANT));
        assertEquals(List.of(), compilation.report());
        assertTrue(compilation.succeeded(), "the source must compile with a constant");
    }

    @ParameterizedTest
    @EnumSource
    void aStringIsNoReason(Mistake mistake, @TempDir Path workDir) throws IOException {
        Javac.Compilation compilation = compile(workDir, mistake.statement.formatted(mistake.given));
        assertFalse(compilation.succeeded(), "the source must not compile");
        List<Diagnostic<? extends JavaFileObject>> errors = compilation.diagnostics().stream()
                .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR).toList();
        assertEquals(List.of(mistake.error.key), errors.stream().map(Diagnostic::getCode).toList(),
                () -> String.valueOf(compilation.report()));
        String message = errors.get(0).getMessage(null);
        assertTrue(message.contains(mistake.type.getCanonicalName()), message);
    }

    /** Compiles {@link #SOURCE} with {@code statement} against the core and the fixtures of this module. */
    private static Javac.Compilation compile(Path workDir, String statement) throws IOException {
        return Javac.compile(new ClassName("Refusing").write(workDir, SOURCE.formatted(statement)),
                ClassPath.holding(GuardResult.class, TestDomain.class));
    }
}
