package consumer;

import static io.github.graphmaquina.test.GraphAssertions.assertThat;
import static io.github.graphmaquina.test.fixtures.TestDomain.entity;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.test.CallInputAssert;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.fixtures.TestDomain.Entity;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import io.github.graphmaquina.test.probe.ActionCall;
import io.github.graphmaquina.test.probe.GuardCall;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Contract of {@link CallInputAssert}: the recorded per-invocation payload, read back by value, by identity
 * and by type, with every unmet expectation inspectable and every bad argument a programming error.
 */
class CallInputAssertionsTest {

    private static final String ELIGIBLE_INPUT = "eligible";

    /** The check of an input whose type must be refused before it. */
    private static final Consumer<String> UNREACHED = (String input) -> {
        throw new AssertionError("unreached");
    };

    private final Entity entity = entity(State.NEW);

    @Test
    void equalityIdentityAndTypedChecksWorkForBothKindsOfCall() {
        String value = new String(ELIGIBLE_INPUT);
        for (CallInputAssert view : views(Optional.of(value))) {
            assertSame(view, view.hasInput(ELIGIBLE_INPUT).hasInputSameAs(value)
                    .inputSatisfies(CharSequence.class, input -> assertSame(value, input)));
            GraphAssertionError error = assertThrows(GraphAssertionError.class,
                    () -> view.hasInputSameAs(new String(ELIGIBLE_INPUT)));
            assertSame(value, error.actual());
            assertEquals(Property.INPUT_IDENTITY.text(), error.property().label());
        }
    }

    @Test
    void missingWrongAndUnexpectedInputsHaveInspectableFailures() {
        for (CallInputAssert view : views(Optional.empty())) {
            assertSame(view, view.hasNoInput());
            GraphAssertionError missing = assertThrows(GraphAssertionError.class, () -> view.hasInput("yes"));
            assertEquals(Property.INPUT.text(), missing.property().label());
            assertEquals("yes", missing.expected());
            assertEquals(null, missing.actual());
            GraphAssertionError typed = assertThrows(GraphAssertionError.class,
                    () -> view.inputSatisfies(String.class, UNREACHED));
            assertEquals(Property.INPUT_TYPE.text(), typed.property().label());
            assertEquals(String.class, typed.expected());
        }
        for (CallInputAssert view : views(Optional.of(7))) {
            GraphAssertionError wrong = assertThrows(GraphAssertionError.class, () -> view.hasInput(8));
            assertEquals(7, wrong.actual());
            assertEquals(8, wrong.expected());
            GraphAssertionError unexpected = assertThrows(GraphAssertionError.class, view::hasNoInput);
            assertEquals(Property.INPUT.text(), unexpected.property().label());
            assertEquals(7, unexpected.actual());
            GraphAssertionError type = assertThrows(GraphAssertionError.class,
                    () -> view.inputSatisfies(String.class, UNREACHED));
            assertEquals(Integer.class, type.actual());
        }
    }

    @Test
    void nullSubjectsFailAsAssertionsAndBadArgumentsRemainProgrammingErrors() {
        CallInputAssert guard = assertThat((GuardCall<Entity, State, Id>) null);
        CallInputAssert action = assertThat((ActionCall<Entity, State, Id>) null);
        assertEquals(Context.GUARD_CALL.text(),
                assertThrows(GraphAssertionError.class, guard::hasNoInput).context().value());
        assertEquals(Context.ACTION_CALL.text(),
                assertThrows(GraphAssertionError.class, action::hasNoInput).context().value());
        for (CallInputAssert view : List.of(guard, action, views(Optional.empty()).getFirst())) {
            assertThrows(NullPointerException.class, () -> view.hasInput(null));
            assertThrows(NullPointerException.class, () -> view.hasInputSameAs(null));
            assertThrows(NullPointerException.class, () -> view.inputSatisfies(null, input -> { }));
            assertThrows(NullPointerException.class, () -> view.inputSatisfies(Object.class, null));
            assertThrows(IllegalArgumentException.class, () -> view.inputSatisfies(int.class, input -> { }));
        }
    }

    @Test
    void nestedAssertionFailuresPropagateUnchanged() {
        AssertionError failure = new AssertionError("domain verdict mismatch");
        for (CallInputAssert view : views(Optional.of("input"))) {
            assertSame(failure, assertThrows(AssertionError.class,
                    () -> view.inputSatisfies(String.class, input -> { throw failure; })));
        }
    }

    private List<CallInputAssert> views(Optional<?> input) {
        return List.of(assertThat(new GuardCall<>(entity, State.NEW, Id.PREPARE, State.READY, input)),
                assertThat(new ActionCall<>(entity, State.NEW, Id.PREPARE, State.READY, 0, input)));
    }
}
