package consumer;

import static consumer.GraphAssertionErrors.assertFailure;
import static io.github.graphmaquina.test.fixtures.CallbackNames.PREPARE_ACTION;
import static io.github.graphmaquina.test.fixtures.TestDomain.entity;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.IgnoreReason;
import io.github.graphmaquina.api.Outcome;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.error.InvalidGraphException;
import io.github.graphmaquina.test.ActionOutcomeAssert;
import io.github.graphmaquina.test.EntityStateAssert;
import io.github.graphmaquina.test.GraphAssert;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.GraphAssertions;
import io.github.graphmaquina.test.GuardResultAssert;
import io.github.graphmaquina.test.InvalidGraphAssert;
import io.github.graphmaquina.test.OutcomeAssert;
import io.github.graphmaquina.test.TransitionFailureAssert;
import io.github.graphmaquina.test.fixtures.TestDomain;
import io.github.graphmaquina.test.fixtures.TestDomain.Entity;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * Contract of {@link GraphAssertions}. The facade adds no behaviour of its own, so every case here reads
 * the subject back through the view it returned: the overload that was chosen, the subject it was handed
 * and the argument checks it must not swallow; the two cases that pin {@code captureFailure} itself read the
 * exception it returns or the failure it raises instead. A null subject reaches the view untouched, because
 * the view is what turns it into an inspectable assertion failure.
 */
class FluentApiTest {

    private static final GraphDefinition<Entity, State, Id> GRAPH = TestDomain.graph(Duration.ofSeconds(1));

    @Test
    void facadePreservesFluentTypes() {
        Entity entity = entity(State.READY);
        Outcome.Applied<Entity, State, Id> result =
                new Outcome.Applied<>(entity, State.NEW, Id.PREPARE, State.READY, List.of(), List.of());
        GraphAssertions.assertThat(result).isApplied().from(State.NEW)
                .movedTo(State.READY).hasEntityState(Entity::state, State.READY);
        GraphAssertions.assertThat(TestDomain.graph(Duration.ofSeconds(1)))
                .transition(State.NEW, Id.PREPARE).isAction().hasActionNamed(PREPARE_ACTION);
    }

    @Test
    void theOutcomeOverloadAssertsOverTheOutcomeItWasGiven() {
        Entity entity = entity(State.NEW);
        Outcome<Entity, State, Id> ignored = new Outcome.Ignored<>(entity, State.NEW, IgnoreReason.NO_WATCH);
        OutcomeAssert<Entity, State, Id> view = GraphAssertions.assertThat(ignored);
        assertSame(view, view.hasEntitySameAs(entity));
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.from(State.READY)),
                Context.OUTCOME, Property.FROM, State.READY, State.NEW);
    }

    @Test
    void theGraphOverloadAssertsOverTheDefinitionItWasGiven() {
        GraphAssert<Entity, State, Id> view = GraphAssertions.assertThat(GRAPH);
        assertSame(view, view.hasInitial(State.NEW));
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasInitial(State.DONE)),
                Context.TEST_DOMAIN, Property.INITIAL, State.DONE, State.NEW);
    }

    @Test
    void theActionOutcomeOverloadAssertsOverTheValueItWasGiven() {
        ActionOutcomeAssert view = GraphAssertions.assertThat(ActionOutcome.failed(Reason.DECLINED.text()));
        assertSame(view, view.hasReason(Reason.DECLINED.text()));
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.isOk()),
                Context.ACTION_OUTCOME, Property.KIND, Variant.OK.text(), Variant.FAILED.text());
    }

    @Test
    void theGuardResultOverloadAssertsOverTheValueItWasGiven() {
        GuardResultAssert view = GraphAssertions.assertThat(GuardResult.reject(Reason.NOT_READY.text()));
        assertSame(view, view.hasReason(Reason.NOT_READY.text()));
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.isPass()),
                Context.GUARD_RESULT, Property.KIND, Variant.PASS.text(), Variant.REJECT.text());
    }

    @Test
    void theEntityOverloadReadsTheStateThroughTheGetter() {
        Entity entity = entity(State.READY);
        EntityStateAssert<Entity, State> view = GraphAssertions.assertThat(entity, Entity::state);
        assertSame(view, view.isIn(State.READY));
        entity.setState(State.DONE);
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.isIn(State.READY)),
                Context.ENTITY, Property.STATE, State.READY, State.DONE);
    }

    @Test
    void anInvalidGraphBindsToTheDslView() {
        InvalidGraphException invalid = assertThrows(InvalidGraphException.class,
                () -> StateGraph.define(TestDomain.KEY).build());
        InvalidGraphAssert view = GraphAssertions.assertThat(invalid);
        assertSame(view, view.hasCodesExactly(DiagnosticCode.SG201));
    }

    /**
     * The facade's own capture helper returns a {@link Throwable}, so it binds to the failure view; the DSL
     * view is reached from there by narrowing, and a subject of any other kind fails as an inspectable
     * assertion rather than as the {@link ClassCastException} a cast would raise.
     */
    @Test
    void aCapturedInvalidGraphIsReachedByNarrowingTheFailureView() {
        Throwable failure = GraphAssertions.captureFailure(
                () -> StateGraph.define(TestDomain.KEY).build());
        GraphAssertions.assertThat(failure).isInvalidGraph().hasCodesExactly(DiagnosticCode.SG201);
        IllegalStateException other = new IllegalStateException(Reason.BOOM.text());
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> GraphAssertions.assertThat(other).isInvalidGraph()),
                Context.FAILURE, Property.TYPE, InvalidGraphException.class, other);
    }

    @Test
    void anyOtherThrowableBindsToTheFailureView() {
        IllegalStateException cause = new IllegalStateException("underlying");
        TransitionFailureAssert view = GraphAssertions.assertThat(new RuntimeException(Reason.BOOM.text(), cause));
        assertSame(view, view.hasCauseSameAs(cause));
        assertFailure(assertThrows(GraphAssertionError.class, () -> view.hasNoCause()),
                Context.FAILURE, Property.CAUSE, Reported.NO_CAUSE, cause);
    }

    @Test
    void captureFailureReturnsTheExceptionTheBodyThrew() {
        IllegalStateException thrown = new IllegalStateException(Reason.BOOM.text());
        assertSame(thrown, GraphAssertions.captureFailure(() -> {
            throw thrown;
        }));
    }

    @Test
    void captureFailureReportsABodyThatCompletedNormally() {
        assertFailure(assertThrows(GraphAssertionError.class, () -> GraphAssertions.captureFailure(() -> { })),
                Context.OPERATION, Property.FAILURE, Reported.AN_EXCEPTION, Reported.COMPLETED_NORMALLY);
    }

    @Test
    void aNullGetterStaysAnArgumentError() {
        Entity entity = entity(State.READY);
        NullPointerException error = assertThrows(NullPointerException.class,
                () -> GraphAssertions.assertThat(entity, (Function<Entity, State>) null));
        assertEquals(ArgumentError.NULL_GETTER.message(), error.getMessage());
    }

    // --- null subjects: the facade hands them on rather than raising an argument error ---------------

    @Test
    void aNullOutcomeFailsAsAnAssertion() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> GraphAssertions.assertThat((Outcome<Entity, State, Id>) null).from(State.NEW)),
                Context.OUTCOME, Property.FROM, State.NEW, null);
    }

    @Test
    void aNullDefinitionFailsAsAnAssertion() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> GraphAssertions.assertThat((GraphDefinition<Entity, State, Id>) null).hasInitial(State.NEW)),
                Context.GRAPH, Property.INITIAL, State.NEW, null);
    }

    @Test
    void aNullActionOutcomeFailsAsAnAssertion() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> GraphAssertions.assertThat((ActionOutcome) null).isOk()),
                Context.ACTION_OUTCOME, Property.KIND, Variant.OK.text(), null);
    }

    @Test
    void aNullGuardResultFailsAsAnAssertion() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> GraphAssertions.assertThat((GuardResult) null).isPass()),
                Context.GUARD_RESULT, Property.KIND, Variant.PASS.text(), null);
    }

    @Test
    void aNullFailureFailsAsAnAssertion() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> GraphAssertions.assertThat((Throwable) null).hasNoCause()),
                Context.FAILURE, Property.CAUSE, Reported.NO_CAUSE, null);
    }

    @Test
    void aNullInvalidGraphFailsAsAnAssertion() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> GraphAssertions.assertThat((InvalidGraphException) null).hasProblemCount(1)),
                Context.INVALID_GRAPH, Property.PROBLEM_COUNT, 1, null);
    }

    @Test
    void aNullEntityFailsAsAnAssertion() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> GraphAssertions.assertThat((Entity) null, Entity::state).isIn(State.READY)),
                Context.ENTITY, Property.STATE, State.READY, null);
    }
}
