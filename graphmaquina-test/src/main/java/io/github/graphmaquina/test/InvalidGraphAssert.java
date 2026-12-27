package io.github.graphmaquina.test;

import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.error.InvalidGraphException;
import io.github.graphmaquina.test.internal.Checks;
import io.github.graphmaquina.test.internal.RootView;
import java.util.List;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Chainable assertion over an {@link InvalidGraphException} raised by {@code build()} of the DSL. It reads
 * the stable problem codes and how many problems were found, never the human-readable text: the wording of a
 * problem is not part of the contract, its code is.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class InvalidGraphAssert {

    private static final ViewContext CONTEXT = RootView.INVALID_GRAPH.context();

    private final InvalidGraphException actual;

    public static InvalidGraphAssert assertThat(InvalidGraphException actual) {
        return new InvalidGraphAssert(actual);
    }

    /** The codes in the order the exception reports them, with their multiplicity: one entry per problem. */
    public InvalidGraphAssert hasCodesExactly(DiagnosticCode... expected) {
        List<DiagnosticCode> wanted = List.of(expected);
        InvalidGraphException failure = Checks.subject(CONTEXT, FixedProperty.CODES, wanted, actual);
        Checks.equal(CONTEXT, FixedProperty.CODES, wanted, failure.codes());
        return this;
    }

    public InvalidGraphAssert hasProblemCount(int expected) {
        InvalidGraphException failure = Checks.subject(CONTEXT, FixedProperty.PROBLEM_COUNT, expected, actual);
        Checks.equal(CONTEXT, FixedProperty.PROBLEM_COUNT, expected, failure.problems().size());
        return this;
    }
}
