package consumer;

import static consumer.GraphAssertionErrors.assertFailure;
import static consumer.ReadyAt.Hour.DUSK;
import static consumer.ReadyAt.Hour.NOON;
import static io.github.graphmaquina.test.fixtures.CallbackNames.FIRST_GUARD;
import static io.github.graphmaquina.test.fixtures.CallbackNames.PAID_GUARD;
import static io.github.graphmaquina.test.fixtures.CallbackNames.SECOND_GUARD;
import static io.github.graphmaquina.test.fixtures.Policy.FINISH_ONLY;
import static io.github.graphmaquina.test.fixtures.Policy.PREPARE_FIRST;
import static io.github.graphmaquina.test.fixtures.TestDomain.entity;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.Eligibility;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardContext;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.RejectionKind;
import io.github.graphmaquina.api.StateMachine;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.name.GuardName;
import io.github.graphmaquina.runtime.StateMachines;
import io.github.graphmaquina.test.EligibilityAssert;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.GraphAssertions;
import io.github.graphmaquina.test.fixtures.TestDomain;
import io.github.graphmaquina.test.fixtures.TestDomain.Entity;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import java.util.Arrays;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Contract of {@link EligibilityAssert}. Every expectation gets a match and a mismatch, each mismatch is read off the
 * fields of the {@link GraphAssertionError} and off its rendered message, an expectation that only an ineligible
 * answer can meet fails as an assertion on an eligible one, and a null subject fails inspectably.
 */
class EligibilityAssertionsTest {

    private static final String VARIANT_MISMATCH = "eligibility: variant expected <Ineligible> but was <Eligible>";

    // --- the variant -------------------------------------------------------------------------------

    @Test
    void anEligibleAnswerIsEligible() {
        EligibilityAssert<Entity, State, Id> view = EligibilityAssert.assertThat(eligible());
        assertSame(view, view.isEligible());
    }

    @Test
    void anIneligibleAnswerIsNotEligible() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(noEdge()).isEligible()),
                Context.ELIGIBILITY, Property.VARIANT, Variant.ELIGIBLE.text(), Variant.INELIGIBLE.text(),
                "eligibility: variant expected <Eligible> but was <Ineligible>");
    }

    @Test
    void anIneligibleAnswerIsIneligible() {
        EligibilityAssert<Entity, State, Id> view = EligibilityAssert.assertThat(guardRejected(FIRST_GUARD));
        assertSame(view, view.isIneligible());
    }

    @Test
    void anEligibleAnswerIsNotIneligible() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(eligible()).isIneligible()),
                Context.ELIGIBILITY, Property.VARIANT, Variant.INELIGIBLE.text(), Variant.ELIGIBLE.text(),
                VARIANT_MISMATCH);
    }

    // --- the kind of the refusal -------------------------------------------------------------------

    @Test
    void anAnswerWithoutAnEdgeHasNoTransition() {
        EligibilityAssert<Entity, State, Id> view = EligibilityAssert.assertThat(noEdge());
        assertSame(view, view.hasNoTransition());
    }

    @Test
    void aGuardRefusalIsNotTheAbsenceOfAnEdge() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(guardRejected(FIRST_GUARD)).hasNoTransition()),
                Context.ELIGIBILITY, Property.KIND, RejectionKind.NO_TRANSITION, RejectionKind.GUARD,
                "eligibility: kind expected <NO_TRANSITION> but was <GUARD>");
    }

    @Test
    void aGuardRefusalNamesTheGuardThatRefused() {
        EligibilityAssert<Entity, State, Id> view = EligibilityAssert.assertThat(guardRejected(FIRST_GUARD));
        assertSame(view, view.isRejectedByGuardNamed(FIRST_GUARD));
    }

    @Test
    void anotherGuardNameIsNotTheGuardThatRefused() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(guardRejected(FIRST_GUARD))
                        .isRejectedByGuardNamed(SECOND_GUARD)),
                Context.ELIGIBILITY, Property.GUARD, Optional.of(SECOND_GUARD), Optional.of(FIRST_GUARD),
                "eligibility: guard expected <Optional[second]> but was <Optional[first]>");
    }

    @Test
    void theAbsenceOfAnEdgeIsNotAGuardRefusal() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(noEdge()).isRejectedByGuardNamed(FIRST_GUARD)),
                Context.ELIGIBILITY, Property.KIND, RejectionKind.GUARD, RejectionKind.NO_TRANSITION,
                "eligibility: kind expected <GUARD> but was <NO_TRANSITION>");
    }

    @Test
    void aDetachedSubmachineIsDetached() {
        EligibilityAssert<Entity, State, Id> view =
                EligibilityAssert.assertThat(ineligible(Reason.NOT_HELD, RejectionKind.DETACHED));
        assertSame(view, view.isDetached());
    }

    @Test
    void theAbsenceOfAnEdgeIsNotDetachment() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(noEdge()).isDetached()),
                Context.ELIGIBILITY, Property.KIND, RejectionKind.DETACHED, RejectionKind.NO_TRANSITION,
                "eligibility: kind expected <DETACHED> but was <NO_TRANSITION>");
    }

    @Test
    void aReservedExitIsReserved() {
        EligibilityAssert<Entity, State, Id> view =
                EligibilityAssert.assertThat(ineligible(Reason.CHILD_ENDS_IT, RejectionKind.RESERVED_EXIT));
        assertSame(view, view.isReservedExit());
    }

    @Test
    void detachmentIsNotAReservedExit() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(ineligible(Reason.NOT_HELD, RejectionKind.DETACHED))
                        .isReservedExit()),
                Context.ELIGIBILITY, Property.KIND, RejectionKind.RESERVED_EXIT, RejectionKind.DETACHED,
                "eligibility: kind expected <RESERVED_EXIT> but was <DETACHED>");
    }

    // --- the reason, the detail and the explanation ------------------------------------------------

    @Test
    void theReasonIsTheConstantOfTheRefusal() {
        EligibilityAssert<Entity, State, Id> view = EligibilityAssert.assertThat(noEdge());
        assertSame(view, view.hasReason(Reason.NOT_READY));
    }

    @Test
    void anotherReasonIsNotTheReason() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(noEdge()).hasReason(Reason.READY)),
                Context.ELIGIBILITY, Property.REASON, Reason.READY, Reason.NOT_READY,
                "eligibility: reason expected <READY> but was <NOT_READY>");
    }

    @Test
    void theDetailIsComparedByValue() {
        EligibilityAssert<Entity, State, Id> view = EligibilityAssert.assertThat(refused(new ReadyAt(NOON)));
        assertSame(view, view.hasReason(Reason.NOT_READY).hasDetail(new ReadyAt(NOON))
                .hasExplanation("ready at noon"));
    }

    @Test
    void anotherDetailIsNotTheDetail() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(refused(new ReadyAt(NOON))).hasDetail(new ReadyAt(DUSK))),
                Context.ELIGIBILITY, Property.DETAIL, Optional.of(new ReadyAt(DUSK)), Optional.of(new ReadyAt(NOON)),
                "eligibility: detail expected <Optional[ReadyAt[hour=DUSK]]> but was <Optional[ReadyAt[hour=NOON]]>");
    }

    @Test
    void aRefusalThatGaveNoDetailHasNone() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(guardRejected(FIRST_GUARD)).hasDetail(new ReadyAt(NOON))),
                Context.ELIGIBILITY, Property.DETAIL, Optional.of(new ReadyAt(NOON)), Optional.empty(),
                "eligibility: detail expected <Optional[ReadyAt[hour=NOON]]> but was <Optional.empty>");
    }

    @Test
    void theExplanationIsTheTextOfTheReasonWhenThereIsNoDetail() {
        EligibilityAssert<Entity, State, Id> view = EligibilityAssert.assertThat(noEdge());
        assertSame(view, view.hasExplanation(Reason.NOT_READY.text()));
    }

    @Test
    void anotherTextIsNotTheExplanation() {
        assertFailure(assertThrows(GraphAssertionError.class, () -> EligibilityAssert.assertThat(
                        refused(new ReadyAt(NOON))).hasExplanation(Reason.NOT_READY.text())),
                Context.ELIGIBILITY, Property.EXPLANATION, Optional.of(Reason.NOT_READY.text()),
                Optional.of("ready at noon"),
                "eligibility: explanation expected <Optional[not ready]> but was <Optional[ready at noon]>");
    }

    // --- what an eligible answer cannot meet -------------------------------------------------------

    @ParameterizedTest
    @MethodSource("expectationsOnlyAnIneligibleAnswerCanMeet")
    void anEligibleAnswerFailsAsAnAssertionNotAsACast(Consumer<EligibilityAssert<Entity, State, Id>> expectation) {
        EligibilityAssert<Entity, State, Id> view = EligibilityAssert.assertThat(eligible());
        assertFailure(assertThrows(GraphAssertionError.class, () -> expectation.accept(view)),
                Context.ELIGIBILITY, Property.VARIANT, Variant.INELIGIBLE.text(), Variant.ELIGIBLE.text(),
                VARIANT_MISMATCH);
    }

    static Stream<Named<Consumer<EligibilityAssert<Entity, State, Id>>>> expectationsOnlyAnIneligibleAnswerCanMeet() {
        return Arrays.stream(IneligibleExpectation.values()).map(IneligibleExpectation::named);
    }

    // --- what both answers report ------------------------------------------------------------------

    @Test
    void theStateTheCheckReadIsReportedByBothAnswers() {
        EligibilityAssert<Entity, State, Id> view = EligibilityAssert.assertThat(eligible());
        assertSame(view, view.from(State.NEW));
        EligibilityAssert.assertThat(noEdge()).from(State.NEW);
    }

    @Test
    void anotherStateIsNotTheStateTheCheckRead() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(eligible()).from(State.READY)),
                Context.ELIGIBILITY, Property.FROM, State.READY, State.NEW,
                "eligibility: from expected <READY> but was <NEW>");
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(noEdge()).from(State.DONE)),
                Context.ELIGIBILITY, Property.FROM, State.DONE, State.NEW,
                "eligibility: from expected <DONE> but was <NEW>");
    }

    @Test
    void theIdentifierTheCheckAskedAboutIsReportedByBothAnswers() {
        EligibilityAssert<Entity, State, Id> view = EligibilityAssert.assertThat(eligible());
        assertSame(view, view.transition(Id.PREPARE));
        EligibilityAssert.assertThat(noEdge()).transition(Id.PREPARE);
    }

    @Test
    void anotherIdentifierIsNotTheOneTheCheckAskedAbout() {
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(eligible()).transition(Id.FINISH)),
                Context.ELIGIBILITY, Property.TRANSITION, Id.FINISH, Id.PREPARE,
                "eligibility: transition expected <FINISH> but was <PREPARE>");
        assertFailure(assertThrows(GraphAssertionError.class,
                () -> EligibilityAssert.assertThat(noEdge()).transition(Id.ABANDON)),
                Context.ELIGIBILITY, Property.TRANSITION, Id.ABANDON, Id.PREPARE,
                "eligibility: transition expected <ABANDON> but was <PREPARE>");
    }

    @Test
    void everyExpectationReturnsTheViewSoThatAChainKeepsItsTypes() {
        EligibilityAssert<Entity, State, Id> view = EligibilityAssert.assertThat(guardRejected(FIRST_GUARD));
        assertSame(view, view.isIneligible().isRejectedByGuardNamed(FIRST_GUARD).hasReason(Reason.NOT_READY)
                .from(State.NEW).transition(Id.PREPARE));
    }

    // --- the facade --------------------------------------------------------------------------------

    @Test
    void theFacadeHandsAnEligibilityToItsOwnView() {
        Eligibility<Entity, State, Id> answer = guardRejected(FIRST_GUARD);
        EligibilityAssert<Entity, State, Id> view = GraphAssertions.assertThat(answer);
        view.isIneligible().isRejectedByGuardNamed(FIRST_GUARD);
        assertFailure(assertThrows(GraphAssertionError.class, () -> GraphAssertions.assertThat(answer).isEligible()),
                Context.ELIGIBILITY, Property.VARIANT, Variant.ELIGIBLE.text(), Variant.INELIGIBLE.text());
    }

    // --- null subjects and null expectations -------------------------------------------------------

    @ParameterizedTest
    @MethodSource("expectationsWithTheirNullSubjectFailure")
    void aNullSubjectFailsAsAnAssertionOnTheFirstExpectation(
            Consumer<EligibilityAssert<Entity, State, Id>> expectation, Property property, Object expected) {
        Eligibility<Entity, State, Id> none = null;
        EligibilityAssert<Entity, State, Id> view = EligibilityAssert.assertThat(none);
        assertFailure(assertThrows(GraphAssertionError.class, () -> expectation.accept(view)),
                Context.ELIGIBILITY, property, expected, null);
    }

    static Stream<Arguments> expectationsWithTheirNullSubjectFailure() {
        Stream<Arguments> variants = Stream.of(
                Arguments.of(named("isEligible", EligibilityAssert::isEligible), Property.VARIANT,
                        Variant.ELIGIBLE.text()),
                Arguments.of(named("isIneligible", EligibilityAssert::isIneligible), Property.VARIANT,
                        Variant.INELIGIBLE.text()));
        Stream<Arguments> refusals = expectationsOnlyAnIneligibleAnswerCanMeet()
                .map((Named<Consumer<EligibilityAssert<Entity, State, Id>>> expectation) ->
                        Arguments.of(expectation, Property.VARIANT, Variant.INELIGIBLE.text()));
        Stream<Arguments> fields = Stream.of(
                Arguments.of(named("from", (EligibilityAssert<Entity, State, Id> view) -> view.from(State.NEW)),
                        Property.FROM, State.NEW),
                Arguments.of(named("transition", (EligibilityAssert<Entity, State, Id> view) ->
                        view.transition(Id.PREPARE)), Property.TRANSITION, Id.PREPARE));
        return Stream.of(variants, refusals, fields).flatMap(Function.identity());
    }

    @Test
    void aNullExpectedIsAnArgumentErrorEvenWhenTheSubjectIsNull() {
        Eligibility<Entity, State, Id> none = null;
        EligibilityAssert<Entity, State, Id> view = EligibilityAssert.assertThat(none);
        assertThrows(NullPointerException.class, () -> view.isRejectedByGuardNamed(null));
        assertThrows(NullPointerException.class, () -> view.hasReason(null));
        assertThrows(NullPointerException.class, () -> view.hasDetail(null));
        assertThrows(NullPointerException.class, () -> view.hasExplanation(null));
        assertThrows(NullPointerException.class, () -> view.from(null));
        assertThrows(NullPointerException.class, () -> view.transition(null));
    }

    // --- against the real engine -------------------------------------------------------------------

    @Test
    void anAnswerOfTheEngineIsEligibleWhenNothingRefusesIt() {
        Entity entity = entity(State.NEW);
        GraphAssertions.assertThat(engine().eligibility(entity, Id.PREPARE))
                .isEligible().from(State.NEW).transition(Id.PREPARE);
    }

    @Test
    void anAnswerOfTheEngineNamesTheGuardThatRefuses() {
        Entity entity = entity(State.READY);
        GraphAssertions.assertThat(engine().eligibility(entity, Id.FINISH))
                .isIneligible().isRejectedByGuardNamed(PAID_GUARD).hasReason(Reason.NOT_PAID)
                .from(State.READY).transition(Id.FINISH);
    }

    @Test
    void anAnswerOfTheEngineSaysThatNoEdgeLeavesTheState() {
        Entity entity = entity(State.NEW);
        GraphAssertions.assertThat(engine().eligibility(entity, Id.FINISH))
                .hasNoTransition().hasReason(PREPARE_FIRST).from(State.NEW).transition(Id.FINISH);
    }

    // --- fixtures ----------------------------------------------------------------------------------

    /** The expectations that only an ineligible answer can meet, by the name of the method each one calls. */
    @RequiredArgsConstructor
    private enum IneligibleExpectation {

        NO_TRANSITION("hasNoTransition", EligibilityAssert::hasNoTransition),
        GUARD("isRejectedByGuardNamed", (EligibilityAssert<Entity, State, Id> view) ->
                view.isRejectedByGuardNamed(FIRST_GUARD)),
        DETACHED("isDetached", EligibilityAssert::isDetached),
        RESERVED_EXIT("isReservedExit", EligibilityAssert::isReservedExit),
        REASON("hasReason", (EligibilityAssert<Entity, State, Id> view) -> view.hasReason(Reason.NOT_READY)),
        DETAIL("hasDetail", (EligibilityAssert<Entity, State, Id> view) -> view.hasDetail(new ReadyAt(NOON))),
        EXPLANATION("hasExplanation", (EligibilityAssert<Entity, State, Id> view) ->
                view.hasExplanation(Reason.NOT_READY.text()));

        private final String labelText;
        private final Consumer<EligibilityAssert<Entity, State, Id>> expectation;

        Named<Consumer<EligibilityAssert<Entity, State, Id>>> named() {
            return Named.of(labelText, expectation);
        }
    }

    private static StateMachine<Entity, State, Id> engine() {
        GraphDefinition<Entity, State, Id> graph = StateGraph.define(TestDomain.KEY)
                .initial(State.NEW).terminal(State.DONE).terminal(State.FAILED)
                .statePolicy(State.NEW, PREPARE_FIRST)
                .statePolicy(State.READY, FINISH_ONLY)
                .transition(Id.PREPARE, State.NEW, State.READY).endTransition()
                .transition(Id.RECOVER, State.NEW, State.FAILED).endTransition()
                .transition(Id.FINISH, State.READY, State.DONE)
                    .guard(PAID_GUARD, (GuardContext<Entity, State, Id> context) ->
                            GuardResult.reject(Reason.NOT_PAID))
                    .endTransition()
                .build();
        return StateMachines.from(graph).state(Entity::state, Entity::setState).build();
    }

    private static Named<Consumer<EligibilityAssert<Entity, State, Id>>> named(
            String name, Consumer<EligibilityAssert<Entity, State, Id>> expectation) {
        return Named.of(name, expectation);
    }

    private static Eligibility<Entity, State, Id> eligible() {
        return new Eligibility.Eligible<>(entity(State.NEW), State.NEW, Id.PREPARE);
    }

    private static Eligibility<Entity, State, Id> noEdge() {
        return ineligible(Reason.NOT_READY, RejectionKind.NO_TRANSITION);
    }

    /** The refusal of a guard that gave {@code detail}. */
    private static Eligibility<Entity, State, Id> refused(ReadyAt detail) {
        return new Eligibility.Ineligible<>(entity(State.NEW), State.NEW, Id.PREPARE, detail.reason(),
                Optional.of(detail), RejectionKind.GUARD, Optional.of(FIRST_GUARD));
    }

    private static Eligibility<Entity, State, Id> guardRejected(GuardName guard) {
        return new Eligibility.Ineligible<>(entity(State.NEW), State.NEW, Id.PREPARE,
                Reason.NOT_READY, Optional.empty(), RejectionKind.GUARD, Optional.of(guard));
    }

    private static Eligibility<Entity, State, Id> ineligible(Reason reason, RejectionKind kind) {
        return new Eligibility.Ineligible<>(entity(State.NEW), State.NEW, Id.PREPARE, reason,
                Optional.empty(), kind, Optional.empty());
    }
}
