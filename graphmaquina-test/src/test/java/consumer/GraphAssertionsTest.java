package consumer;

import static consumer.GraphAssertionErrors.assertFailure;
import static io.github.graphmaquina.test.fixtures.CallbackNames.PREPARE_ACTION;
import static io.github.graphmaquina.test.fixtures.CallbackNames.READY_CONDITION;
import static io.github.graphmaquina.test.fixtures.CallbackNames.REMOTE_GUARD;
import static io.github.graphmaquina.test.fixtures.Policy.FINISH_ONLY;
import static io.github.graphmaquina.test.fixtures.Policy.PREPARE_FIRST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.ActionOutcome;
import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.test.AutomaticEdgesAssert;
import io.github.graphmaquina.test.GraphAssert;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.fixtures.AutomaticDomain;
import io.github.graphmaquina.test.fixtures.EntityId;
import io.github.graphmaquina.test.fixtures.Policy;
import io.github.graphmaquina.test.fixtures.TerminalText;
import io.github.graphmaquina.test.fixtures.TestDomain;
import io.github.graphmaquina.test.fixtures.TestDomain.Entity;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * Contract of {@link GraphAssert}. Every expectation gets a match and a mismatch read off the fields of the
 * {@link GraphAssertionError}, every one but {@code rejects} gets its own null-subject case, and the edge
 * selector is pinned to the pair of an origin and an identifier — never to a destination.
 */
class GraphAssertionsTest {

    /** State enum of a second machine, used as the state of a graph that declares a watch. */
    enum WatchState { WAITING, DONE }

    /** Transition identifiers of that second machine. */
    enum WatchId { FINISH }

    /** An enum that belongs to no graph under test, used to reach the selectors through raw types. */
    enum Foreign { OTHER }

    /**
     * States of two small graphs: one that cycles for ever and therefore declares no terminal, and one whose
     * two identifiers leave {@code A} for the terminal {@code B}.
     */
    enum Cycle { A, B }

    /**
     * Transition identifiers of both graphs over {@link Cycle}; in the parallel one {@code BACK} also leaves
     * {@code A} for {@code B}.
     */
    enum CycleId { FORWARD, BACK }

    /** What {@code NEW} says to {@code ABANDON} alone, instead of its default. */
    @Getter
    @RequiredArgsConstructor
    private enum Refusal implements RejectionReason {

        NEVER_ABANDONED("a new entity is never abandoned");

        private final String text;
    }

    private static final Duration TIMEOUT = Duration.ofSeconds(1);
    private static final Context GRAPH = Context.TEST_DOMAIN;

    // --- terminals ---------------------------------------------------------------------------------

    @Test
    void terminalExpectationDoesNotAcceptAnExtraTerminal() {
        GraphDefinition<Entity, State, Id> graph = TestDomain.graph(Duration.ofSeconds(1));
        assertThrows(GraphAssertionError.class,
                () -> GraphAssert.assertThat(graph).hasTerminalsExactly(State.DONE));
        GraphAssert.assertThat(graph).hasTerminalsExactly(State.DONE, State.FAILED);
    }

    @Test
    void aMissingTerminalIsReportedAsASetMismatch() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.assertThat(TestDomain.graph(TIMEOUT)).hasTerminalsExactly(State.DONE));
        assertFailure(error, GRAPH, Property.TERMINALS, Set.of(State.DONE), Set.of(State.DONE, State.FAILED));
    }

    @Test
    void anUnexpectedTerminalIsReportedAsASetMismatch() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.assertThat(TestDomain.graph(TIMEOUT))
                        .hasTerminalsExactly(State.DONE, State.FAILED, State.READY));
        assertFailure(error, GRAPH, Property.TERMINALS, Set.of(State.DONE, State.FAILED, State.READY),
                Set.of(State.DONE, State.FAILED));
    }

    @Test
    void terminalsAreComparedAsASetSoOrderAndRepetitionDoNotMatter() {
        GraphAssert<Entity, State, Id> graph = GraphAssert.assertThat(TestDomain.graph(TIMEOUT));
        assertSame(graph, graph.hasTerminalsExactly(State.FAILED, State.DONE));
        graph.hasTerminalsExactly(State.DONE, State.FAILED, State.DONE);
    }

    @Test
    void aGraphWithoutTerminalsMatchesAnEmptyExpectation() {
        GraphAssert.assertThat(graphWithoutTerminals()).hasTerminalsExactly();
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.assertThat(TestDomain.graph(TIMEOUT)).hasTerminalsExactly());
        assertFailure(error, GRAPH, Property.TERMINALS, Set.of(), Set.of(State.DONE, State.FAILED));
    }

    @Test
    void aGraphWithoutTerminalsDoesNotMatchATerminalExpectation() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.assertThat(graphWithoutTerminals()).hasTerminalsExactly(Cycle.B));
        assertEquals(Property.TERMINALS.text(), error.property().label());
        assertEquals(Set.of(Cycle.B), error.expected());
        assertEquals(Set.of(), error.actual());
    }

    // --- initial -----------------------------------------------------------------------------------

    @Test
    void theInitialStateIsComparedExactly() {
        GraphAssert<Entity, State, Id> graph = GraphAssert.assertThat(TestDomain.graph(TIMEOUT));
        assertSame(graph, graph.hasInitial(State.NEW));
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> graph.hasInitial(State.READY));
        assertFailure(error, GRAPH, Property.INITIAL, State.READY, State.NEW);
    }

    // --- automatic chain ---------------------------------------------------------------------------

    @Test
    void theAutomaticChainIsComparedExactly() {
        GraphAssert<Entity, State, Id> afterCommit = GraphAssert.assertThat(AutomaticDomain.graph());
        assertSame(afterCommit, afterCommit.hasAutomaticChain(AutomaticChain.AFTER_COMMIT));
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> afterCommit.hasAutomaticChain(AutomaticChain.ON_ADVANCE));
        assertFailure(error, GRAPH, Property.AUTOMATIC_CHAIN, AutomaticChain.ON_ADVANCE, AutomaticChain.AFTER_COMMIT);
        GraphAssert<Entity, State, Id> onAdvance = GraphAssert.assertThat(AutomaticDomain.onAdvanceGraph());
        assertSame(onAdvance, onAdvance.hasAutomaticChain(AutomaticChain.ON_ADVANCE));
        error = assertThrows(GraphAssertionError.class,
                () -> onAdvance.hasAutomaticChain(AutomaticChain.AFTER_COMMIT));
        assertFailure(error, GRAPH, Property.AUTOMATIC_CHAIN, AutomaticChain.AFTER_COMMIT, AutomaticChain.ON_ADVANCE);
        assertEquals(ArgumentError.NULL_EXPECTED.message(), assertThrows(NullPointerException.class,
                () -> onAdvance.hasAutomaticChain(null)).getMessage());
    }

    @Test
    void nullDefinitionFailsHasAutomaticChainWithContext() {
        assertNullGraph(Property.AUTOMATIC_CHAIN, AutomaticChain.ON_ADVANCE,
                graph -> graph.hasAutomaticChain(AutomaticChain.ON_ADVANCE));
    }

    // --- declared identifiers ----------------------------------------------------------------------

    @Test
    void theIdentifiersOfAStateAreTheOnesThatDeclareAnEdgeFromIt() {
        GraphAssert<Entity, State, Id> graph = GraphAssert.assertThat(TestDomain.graph(TIMEOUT));
        assertSame(graph, graph.hasTransitionsExactly(State.NEW, Id.PREPARE, Id.RECOVER));
        graph.hasTransitionsExactly(State.READY, Id.FINISH);
        graph.hasTransitionsExactly(State.DONE);
    }

    @Test
    void twoIdentifiersThatReachTheSameStateAreTwoEntries() {
        GraphAssert.assertThat(parallelGraph())
                .hasTransitionsExactly(Cycle.A, CycleId.FORWARD, CycleId.BACK)
                .transition(Cycle.A, CycleId.FORWARD).hasTarget(Cycle.B);
        GraphAssert.assertThat(parallelGraph()).transition(Cycle.A, CycleId.BACK).hasTarget(Cycle.B);
    }

    @Test
    void aMissingIdentifierIsReportedAgainstItsOwnState() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.assertThat(TestDomain.graph(TIMEOUT))
                        .hasTransitionsExactly(State.NEW, Id.PREPARE));
        assertFailure(error, GRAPH.state(State.NEW), Property.TRANSITIONS, Set.of(Id.PREPARE),
                Set.of(Id.PREPARE, Id.RECOVER));
    }

    @Test
    void aTerminalStateDeclaresNoIdentifierAtAll() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.assertThat(TestDomain.graph(TIMEOUT))
                        .hasTransitionsExactly(State.DONE, Id.FINISH));
        assertFailure(error, GRAPH.state(State.DONE), Property.TRANSITIONS, Set.of(Id.FINISH), Set.of());
    }

    // --- absence -----------------------------------------------------------------------------------

    @Test
    void anIdentifierWithoutAnEdgeFromThatStateIsAbsent() {
        GraphAssert<Entity, State, Id> graph = GraphAssert.assertThat(TestDomain.graph(TIMEOUT));
        assertSame(graph, graph.hasNoTransition(State.NEW, Id.ABANDON));
        graph.hasNoTransition(State.NEW, Id.FINISH);
        graph.hasNoTransition(State.READY, Id.PREPARE);
        graph.hasNoTransition(State.DONE, Id.FINISH);
    }

    @Test
    void aDeclaredEdgeIsReportedByItsDestinationWhenAbsenceWasExpected() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.assertThat(TestDomain.graph(TIMEOUT))
                        .hasNoTransition(State.NEW, Id.PREPARE));
        assertFailure(error, GRAPH.state(State.NEW).edge(Id.PREPARE), Property.TRANSITION, Optional.empty(),
                Optional.of(State.READY));
    }

    // --- policies ----------------------------------------------------------------------------------

    @Test
    void everyStateCarriesARejectionPolicy() {
        GraphDefinition<Entity, State, Id> graph = TestDomain.graph(TIMEOUT);
        Map<State, Policy> declared = Map.of(State.NEW, PREPARE_FIRST, State.READY, FINISH_ONLY);
        Map<State, TerminalText> generated = Map.of(State.DONE, TerminalText.DONE, State.FAILED, TerminalText.FAILED);
        assertEquals(State.values().length, declared.size() + generated.size(), "this test must list every state");
        declared.forEach((State state, Policy reason) ->
                GraphAssert.assertThat(graph).policy(state).hasDefaultReason(reason).rejects(Id.ABANDON, reason));
        generated.forEach((State state, TerminalText expected) -> {
            assertEquals(expected.text(), graph.policy(state).otherwise().text());
            assertEquals(expected.text(), graph.policy(state).reasonFor(Id.ABANDON).text());
        });
    }

    /** The library words the reason of a terminal state itself, so no constant is equal to it. */
    @Test
    void theGeneratedReasonOfATerminalStateIsNoConstant() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.assertThat(TestDomain.graph(TIMEOUT)).policy(State.DONE)
                        .hasDefaultReason(PREPARE_FIRST));
        assertEquals(GRAPH.policy(State.DONE).text() + ": default reason expected <PREPARE_FIRST> but was <"
                + TerminalText.DONE.text() + ">", error.getMessage());
    }

    @Test
    void aDeclaredRejectionReplacesTheDefaultForThatIdentifierAlone() {
        GraphDefinition<Entity, State, Id> graph = graphWithADeclaredRejection();
        GraphAssert.assertThat(graph).policy(State.NEW)
                .hasDefaultReason(PREPARE_FIRST)
                .rejects(Id.ABANDON, Refusal.NEVER_ABANDONED)
                .rejects(Id.FINISH, PREPARE_FIRST);
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.assertThat(graph).policy(State.NEW).rejects(Id.ABANDON, PREPARE_FIRST));
        assertFailure(error, GRAPH.policy(State.NEW).answerTo(Id.ABANDON), Property.REASON, PREPARE_FIRST,
                Refusal.NEVER_ABANDONED);
    }

    @Test
    void aPolicyMismatchIsReportedAgainstItsOwnState() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.assertThat(TestDomain.graph(TIMEOUT)).policy(State.READY)
                        .hasDefaultReason(PREPARE_FIRST));
        assertFailure(error, GRAPH.policy(State.READY), Property.DEFAULT_REASON, PREPARE_FIRST, FINISH_ONLY);
    }

    @Test
    void aPolicyCannotAssertRejectionOfAnExistingTransition() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.assertThat(TestDomain.graph(TIMEOUT)).policy(State.NEW)
                        .rejects(Id.PREPARE, PREPARE_FIRST));
        assertFailure(error, GRAPH.policy(State.NEW).answerTo(Id.PREPARE), Property.TRANSITION, Optional.empty(),
                Optional.of(State.READY));
    }

    // --- asynchrony --------------------------------------------------------------------------------

    @Test
    void asynchronyIsReadOffTheDefinition() {
        GraphAssert<Entity, State, Id> asynchronous = GraphAssert.assertThat(TestDomain.graph(TIMEOUT));
        assertSame(asynchronous, asynchronous.hasAsync());
        GraphAssert<Entity, State, Id> synchronous = GraphAssert.assertThat(synchronousGraph());
        assertSame(synchronous, synchronous.hasNoAsync());
        assertFailure(assertThrows(GraphAssertionError.class, synchronous::hasAsync),
                GRAPH, Property.ASYNC, Boolean.TRUE, Boolean.FALSE);
        assertFailure(assertThrows(GraphAssertionError.class, asynchronous::hasNoAsync),
                GRAPH, Property.ASYNC, Boolean.FALSE, Boolean.TRUE);
    }

    @Test
    void aGraphWhoseOnlyAsynchronyIsAGuardIsStillAsynchronous() {
        GraphDefinition<Entity, State, Id> graph = syncActionWithAsyncGuard();
        GraphAssert<Entity, State, Id> view = GraphAssert.assertThat(graph);
        assertSame(view, view.hasAsync());
        assertFailure(assertThrows(GraphAssertionError.class, view::hasNoAsync),
                GRAPH, Property.ASYNC, Boolean.FALSE, Boolean.TRUE);
    }

    // --- watches -----------------------------------------------------------------------------------

    @Test
    void aDeclaredWatchIsReportedByTheStateThatCarriesIt() {
        GraphDefinition<String, WatchState, WatchId> graph = graphWithAWatch();
        GraphAssert<String, WatchState, WatchId> view = GraphAssert.assertThat(graph);
        assertSame(view, view.hasNoWatch(WatchState.DONE));
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> view.hasNoWatch(WatchState.WAITING));
        assertEquals(Context.graph(String.class, WatchState.class).state(WatchState.WAITING).text(),
                error.context().value());
        assertEquals(Property.WATCH.text(), error.property().label());
        assertEquals(Optional.empty(), error.expected());
        assertEquals(graph.watch(WatchState.WAITING), error.actual());
    }

    @Test
    void aGraphWithoutWatchesSatisfiesHasNoWatchOnEveryState() {
        GraphAssert<Entity, State, Id> graph = GraphAssert.assertThat(TestDomain.graph(TIMEOUT));
        for (State state : State.values()) {
            graph.hasNoWatch(state);
        }
    }

    // --- edge selection ----------------------------------------------------------------------------

    @Test
    void theEdgeSelectorReachesEveryDeclaredEdge() {
        GraphAssert<Entity, State, Id> graph = GraphAssert.assertThat(TestDomain.graph(TIMEOUT));
        graph.transition(State.NEW, Id.PREPARE).isAction().hasTarget(State.READY);
        graph.transition(State.NEW, Id.RECOVER).isMove().hasTarget(State.FAILED);
        graph.transition(State.READY, Id.FINISH).isMove().hasTarget(State.DONE);
    }

    /**
     * A foreign identifier could satisfy an expectation of absence by accident, {@code hasNoTransition} and
     * {@code rejects} alike: the index is keyed by {@code (from, id)}, so a constant of another enum would
     * simply miss it and report a green absence. Every selector that names an identifier refuses one that is
     * not in the machine's catalogue.
     */
    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void aForeignEnumIsRejectedBeforeTheDefinitionIsQueried() {
        GraphAssert raw = GraphAssert.assertThat(TestDomain.graph(TIMEOUT));
        IllegalArgumentException from = assertThrows(IllegalArgumentException.class,
                () -> raw.transition(Foreign.OTHER, Id.PREPARE));
        assertTrue(from.getMessage().startsWith(ArgumentError.FOREIGN_FROM.message()), from.getMessage());
        IllegalArgumentException identifier = assertThrows(IllegalArgumentException.class,
                () -> raw.transition(State.NEW, Foreign.OTHER));
        assertTrue(identifier.getMessage().startsWith(ArgumentError.FOREIGN_TRANSITION.message()),
                identifier.getMessage());
        IllegalArgumentException state = assertThrows(IllegalArgumentException.class,
                () -> raw.hasTransitionsExactly(Foreign.OTHER));
        assertTrue(state.getMessage().startsWith(ArgumentError.FOREIGN_FROM.message()), state.getMessage());
        IllegalArgumentException absent = assertThrows(IllegalArgumentException.class,
                () -> raw.hasNoTransition(Foreign.OTHER, Id.PREPARE));
        assertTrue(absent.getMessage().startsWith(ArgumentError.FOREIGN_FROM.message()), absent.getMessage());
        IllegalArgumentException absentIdentifier = assertThrows(IllegalArgumentException.class,
                () -> raw.hasNoTransition(State.NEW, Foreign.OTHER));
        assertTrue(absentIdentifier.getMessage().startsWith(ArgumentError.FOREIGN_TRANSITION.message()),
                absentIdentifier.getMessage());
        IllegalArgumentException policy = assertThrows(IllegalArgumentException.class,
                () -> raw.policy(Foreign.OTHER));
        assertTrue(policy.getMessage().startsWith(ArgumentError.FOREIGN_STATE.message()), policy.getMessage());
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class,
                () -> raw.policy(State.NEW).rejects(Foreign.OTHER, PREPARE_FIRST));
        assertTrue(rejected.getMessage().startsWith(ArgumentError.FOREIGN_TRANSITION.message()),
                rejected.getMessage());
        IllegalArgumentException watched = assertThrows(IllegalArgumentException.class,
                () -> raw.hasNoWatch(Foreign.OTHER));
        assertTrue(watched.getMessage().startsWith(ArgumentError.FOREIGN_STATE.message()), watched.getMessage());
    }

    // --- automatic edges ---------------------------------------------------------------------------

    @Test
    void theAutomaticEdgesOfAStateAreListedInTheOrderTheyAreTried() {
        GraphAssert<Entity, State, Id> graph = GraphAssert.assertThat(AutomaticDomain.graph());
        graph.automaticFrom(State.NEW).containsExactly(Id.PREPARE);
        graph.automaticFrom(State.READY).containsExactly(Id.FINISH, Id.ABANDON);
        graph.automaticFrom(State.FAILED).containsExactly(Id.FINISH);
    }

    @Test
    void aMatchOfTheAutomaticEdgesReturnsItsOwnView() {
        AutomaticEdgesAssert<Id> edges = GraphAssert.assertThat(AutomaticDomain.graph()).automaticFrom(State.READY);
        assertSame(edges, edges.containsExactly(Id.FINISH, Id.ABANDON));
    }

    @Test
    void aStateWithoutAutomaticEdgesMatchesAnEmptyExpectationOnly() {
        GraphAssert<Entity, State, Id> graph = GraphAssert.assertThat(AutomaticDomain.graph());
        graph.automaticFrom(State.DONE).containsExactly();
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> graph.automaticFrom(State.DONE).containsExactly(Id.FINISH)),
                GRAPH.state(State.DONE).then(Part.AUTOMATIC), Property.AUTOMATIC_TRANSITIONS, List.of(Id.FINISH),
                List.of());
    }

    @Test
    void theOrderAndTheMembersAreBothPartOfTheExpectation() {
        GraphAssert<Entity, State, Id> graph = GraphAssert.assertThat(AutomaticDomain.graph());
        Context context = GRAPH.state(State.READY).then(Part.AUTOMATIC);
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> graph.automaticFrom(State.READY).containsExactly(Id.ABANDON, Id.FINISH)),
                context, Property.AUTOMATIC_TRANSITIONS, List.of(Id.ABANDON, Id.FINISH),
                List.of(Id.FINISH, Id.ABANDON));
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> graph.automaticFrom(State.READY).containsExactly(Id.FINISH)),
                context, Property.AUTOMATIC_TRANSITIONS, List.of(Id.FINISH), List.of(Id.FINISH, Id.ABANDON));
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> graph.automaticFrom(State.NEW).containsExactly(Id.PREPARE, Id.PREPARE)),
                GRAPH.state(State.NEW).then(Part.AUTOMATIC), Property.AUTOMATIC_TRANSITIONS,
                List.of(Id.PREPARE, Id.PREPARE),
                List.of(Id.PREPARE));
    }

    @Test
    void aManualEdgeIsNotListedAsAutomatic() {
        GraphAssert<Entity, State, Id> graph = GraphAssert.assertThat(AutomaticDomain.graph());
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> graph.automaticFrom(State.NEW).containsExactly(Id.PREPARE, Id.RECOVER)),
                GRAPH.state(State.NEW).then(Part.AUTOMATIC), Property.AUTOMATIC_TRANSITIONS,
                List.of(Id.PREPARE, Id.RECOVER),
                List.of(Id.PREPARE));
    }

    @Test
    void aNullAmongTheExpectedIdentifiersIsAnAssertionFailureNotACrash() {
        GraphAssert<Entity, State, Id> graph = GraphAssert.assertThat(AutomaticDomain.graph());
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> graph.automaticFrom(State.NEW).containsExactly(Id.PREPARE, null));
        assertFailure(error, GRAPH.state(State.NEW).then(Part.AUTOMATIC), Property.AUTOMATIC_TRANSITIONS,
                Arrays.asList(Id.PREPARE, null),
                List.of(Id.PREPARE));
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void automaticFromRefusesAForeignStateAndANullOne() {
        GraphAssert raw = GraphAssert.assertThat(AutomaticDomain.graph());
        IllegalArgumentException state = assertThrows(IllegalArgumentException.class,
                () -> raw.automaticFrom(Foreign.OTHER));
        assertTrue(state.getMessage().startsWith(ArgumentError.FOREIGN_STATE.message()), state.getMessage());
        assertEquals(ArgumentError.NULL_STATE.message(), assertThrows(NullPointerException.class,
                () -> raw.automaticFrom(null)).getMessage());
    }

    @Test
    void nullDefinitionFailsAutomaticFromWithContext() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.<Entity, State, Id>assertThat(null).automaticFrom(State.NEW)
                        .containsExactly(Id.PREPARE));
        assertFailure(error, Context.GRAPH.state(State.NEW).then(Part.AUTOMATIC), Property.AUTOMATIC_TRANSITIONS,
                List.of(Id.PREPARE),
                null);
    }

    // --- messages and required arguments -----------------------------------------------------------

    @Test
    void theFailureMessageNamesTheQualifiedMachineTheContextAndTheProperty() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.assertThat(TestDomain.graph(TIMEOUT)).hasInitial(State.READY));
        assertEquals(GRAPH + ": initial expected <READY> but was <NEW>", error.getMessage());
    }

    @Test
    void aNullRequiredArgumentIsAnArgumentErrorNotAnAssertionFailure() {
        GraphAssert<Entity, State, Id> graph = GraphAssert.assertThat(TestDomain.graph(TIMEOUT));
        assertEquals(ArgumentError.NULL_EXPECTED.message(), assertThrows(NullPointerException.class,
                () -> graph.hasInitial(null)).getMessage());
        assertEquals(ArgumentError.NULL_FROM.message(), assertThrows(NullPointerException.class,
                () -> graph.hasTransitionsExactly(null, Id.PREPARE)).getMessage());
        assertEquals(ArgumentError.NULL_STATE.message(), assertThrows(NullPointerException.class,
                () -> graph.hasNoWatch(null)).getMessage());
        assertEquals(ArgumentError.NULL_STATE.message(), assertThrows(NullPointerException.class,
                () -> graph.policy(null)).getMessage());
        assertEquals(ArgumentError.NULL_FROM.message(), assertThrows(NullPointerException.class,
                () -> graph.transition(null, Id.PREPARE)).getMessage());
        assertEquals(ArgumentError.NULL_TRANSITION.message(), assertThrows(NullPointerException.class,
                () -> graph.transition(State.NEW, null)).getMessage());
        assertEquals(ArgumentError.NULL_FROM.message(), assertThrows(NullPointerException.class,
                () -> graph.hasNoTransition(null, Id.PREPARE)).getMessage());
        assertEquals(ArgumentError.NULL_TRANSITION.message(), assertThrows(NullPointerException.class,
                () -> graph.hasNoTransition(State.NEW, null)).getMessage());
        assertThrows(NullPointerException.class,
                () -> graph.hasTerminalsExactly(State.DONE, null));
        assertThrows(NullPointerException.class,
                () -> graph.hasTransitionsExactly(State.NEW, Id.PREPARE, null));
    }

    // --- one null-subject case per expectation method, except rejects ------------------------------

    @Test
    void nullDefinitionFailsHasInitialWithContext() {
        assertNullGraph(Property.INITIAL, State.NEW, graph -> graph.hasInitial(State.NEW));
    }

    @Test
    void nullDefinitionFailsHasTerminalsExactlyWithContext() {
        assertNullGraph(Property.TERMINALS, Set.of(State.DONE), graph -> graph.hasTerminalsExactly(State.DONE));
    }

    @Test
    void nullDefinitionFailsHasTransitionsExactlyWithContext() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.<Entity, State, Id>assertThat(null)
                        .hasTransitionsExactly(State.NEW, Id.PREPARE));
        assertFailure(error, Context.GRAPH.state(State.NEW), Property.TRANSITIONS, Set.of(Id.PREPARE), null);
    }

    @Test
    void nullDefinitionFailsHasNoTransitionWithContext() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.<Entity, State, Id>assertThat(null)
                        .hasNoTransition(State.NEW, Id.PREPARE));
        assertFailure(error, Context.GRAPH.state(State.NEW).edge(Id.PREPARE), Property.TRANSITION, Optional.empty(),
                null);
    }

    @Test
    void nullDefinitionFailsHasAsyncWithContext() {
        assertNullGraph(Property.ASYNC, Boolean.TRUE, GraphAssert::hasAsync);
    }

    @Test
    void nullDefinitionFailsHasNoAsyncWithContext() {
        assertNullGraph(Property.ASYNC, Boolean.FALSE, GraphAssert::hasNoAsync);
    }

    @Test
    void nullDefinitionFailsHasNoWatchWithContext() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.<Entity, State, Id>assertThat(null).hasNoWatch(State.NEW));
        assertFailure(error, Context.GRAPH.state(State.NEW), Property.WATCH, Optional.empty(), null);
    }

    @Test
    void nullDefinitionFailsThePolicyView() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> GraphAssert.<Entity, State, Id>assertThat(null).policy(State.NEW)
                        .hasDefaultReason(PREPARE_FIRST));
        assertFailure(error, Context.GRAPH.policy(State.NEW), Property.DEFAULT_REASON, PREPARE_FIRST, null);
    }

    // --- helpers -----------------------------------------------------------------------------------

    private static void assertNullGraph(Property property, Object expected,
            Consumer<GraphAssert<Entity, State, Id>> expectation) {
        GraphAssert<Entity, State, Id> graph = GraphAssert.assertThat(null);
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> expectation.accept(graph));
        assertFailure(error, Context.GRAPH, property, expected, null);
    }

    private static GraphDefinition<Entity, State, Id> synchronousGraph() {
        return StateGraph.define(TestDomain.KEY).initial(State.NEW)
                .terminal(State.DONE).terminal(State.FAILED)
                .statePolicy(State.NEW, PREPARE_FIRST)
                .statePolicy(State.READY, FINISH_ONLY)
                .transition(Id.PREPARE, State.NEW, State.READY)
                    .action(PREPARE_ACTION, ctx -> ActionOutcome.ok()).endTransition()
                .transition(Id.RECOVER, State.NEW, State.FAILED).endTransition()
                .transition(Id.FINISH, State.READY, State.DONE).endTransition()
                .build();
    }

    private static GraphDefinition<Entity, State, Id> syncActionWithAsyncGuard() {
        return StateGraph.define(TestDomain.KEY).initial(State.NEW)
                .terminal(State.DONE).terminal(State.FAILED)
                .statePolicy(State.NEW, PREPARE_FIRST)
                .statePolicy(State.READY, FINISH_ONLY)
                .transition(Id.PREPARE, State.NEW, State.READY)
                    .action(PREPARE_ACTION, ctx -> ActionOutcome.ok())
                    .asyncGuard(REMOTE_GUARD, ctx -> CompletableFuture.completedFuture(GuardResult.pass()))
                    .endTransition()
                .transition(Id.RECOVER, State.NEW, State.FAILED).endTransition()
                .transition(Id.FINISH, State.READY, State.DONE).endTransition()
                .build();
    }

    private static GraphDefinition<Entity, State, Id> graphWithADeclaredRejection() {
        return StateGraph.define(TestDomain.KEY).initial(State.NEW)
                .terminal(State.DONE).terminal(State.FAILED)
                .statePolicy(State.NEW, PREPARE_FIRST)
                .statePolicy(State.READY, FINISH_ONLY)
                .reject(State.NEW, Id.ABANDON, Refusal.NEVER_ABANDONED)
                .transition(Id.PREPARE, State.NEW, State.READY)
                    .action(PREPARE_ACTION, ctx -> ActionOutcome.ok()).endTransition()
                .transition(Id.RECOVER, State.NEW, State.FAILED).endTransition()
                .transition(Id.FINISH, State.READY, State.DONE).endTransition()
                .build();
    }

    private static GraphDefinition<String, Cycle, CycleId> graphWithoutTerminals() {
        return StateGraph.define(MachineKey.of(String.class, Cycle.class, CycleId.class))
                .initial(Cycle.A).allowsCycle(Cycle.A)
                .statePolicy(Cycle.A, Policy.UNREAD).statePolicy(Cycle.B, Policy.UNREAD)
                .transition(CycleId.FORWARD, Cycle.A, Cycle.B).endTransition()
                .transition(CycleId.BACK, Cycle.B, Cycle.A).endTransition()
                .build();
    }

    /** Two identifiers leaving {@code A} for the same destination, told apart by their identifiers. */
    private static GraphDefinition<String, Cycle, CycleId> parallelGraph() {
        return StateGraph.define(MachineKey.of(String.class, Cycle.class, CycleId.class))
                .initial(Cycle.A).terminal(Cycle.B)
                .statePolicy(Cycle.A, Policy.UNREAD)
                .transition(CycleId.FORWARD, Cycle.A, Cycle.B).endTransition()
                .transition(CycleId.BACK, Cycle.A, Cycle.B).endTransition()
                .build();
    }

    private static GraphDefinition<String, WatchState, WatchId> graphWithAWatch() {
        return StateGraph.define(MachineKey.of(String.class, WatchState.class, WatchId.class))
                .initial(WatchState.WAITING).terminal(WatchState.DONE)
                .statePolicy(WatchState.WAITING, Policy.UNREAD)
                .transition(WatchId.FINISH, WatchState.WAITING, WatchState.DONE).endTransition()
                .watch(WatchState.WAITING, TestDomain.KEY, owner -> List.<Entity>of(),
                        peer -> Optional.of(EntityId.OWNER.text()))
                    .when(READY_CONDITION,
                            (owner, peers, view) -> { throw new AssertionError(Reason.CONDITION_RAN.text()); })
                        .execute(WatchId.FINISH)
                    .endWatch()
                .build();
    }
}
