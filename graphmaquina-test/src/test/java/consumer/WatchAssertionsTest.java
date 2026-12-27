package consumer;

import static consumer.GraphAssertionErrors.assertFailure;
import static io.github.graphmaquina.test.fixtures.CallbackNames.READY_CONDITION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.WatchCondition;
import io.github.graphmaquina.dsl.GraphBuilder;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.dsl.WatchBuilder;
import io.github.graphmaquina.name.ConditionName;
import io.github.graphmaquina.test.GraphAssert;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.WatchAssert;
import io.github.graphmaquina.test.WatchRuleExpectation;
import io.github.graphmaquina.test.fixtures.EntityId;
import io.github.graphmaquina.test.fixtures.Policy;
import io.github.graphmaquina.test.fixtures.TestDomain;
import io.github.graphmaquina.test.fixtures.TestDomain.Entity;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Contract of {@link WatchAssert}. A rule names the identifier of the owner's transition it executes, not a
 * destination, so two identifiers that reach the same state stay distinguishable. The rules are compared in
 * declaration order and with their multiplicity; both expectations get a match and a mismatch read off the
 * fields of the {@link GraphAssertionError}, both get their own null-subject case, and no case ever lets a
 * watch condition run.
 */
class WatchAssertionsTest {

    /** States of the watching machine. Two watchable destinations, so a rule cannot borrow another's edge. */
    enum WatchState { WAITING, DONE, CANCELLED }

    /** Identifiers of the watching machine; {@code AGAIN} is a second edge to the same destination. */
    enum WatchId { FINISH, CANCEL, AGAIN }

    /** An enum that belongs to no graph under test, used to reach the watches through raw types. */
    enum Foreign { OTHER }

    private static final ConditionName FIRST_CONDITION = new ConditionName("first");
    private static final ConditionName SECOND_CONDITION = new ConditionName("second");

    private static final Context WATCH =
            Context.graph(String.class, WatchState.class).watch(WatchState.WAITING);

    @Test
    void watchOrderIsCheckedWithoutEvaluatingConditions() {
        AtomicInteger calls = new AtomicInteger();
        WatchCondition<String, Entity, State, Id> condition = (owner, peers, view) -> {
            calls.incrementAndGet();
            return true;
        };
        GraphDefinition<String, WatchState, WatchId> graph = base()
                .watch(WatchState.WAITING, TestDomain.KEY, owner -> List.<Entity>of(),
                        peer -> Optional.of(EntityId.OWNER.text()))
                    .when(FIRST_CONDITION, condition).execute(WatchId.FINISH)
                    .when(SECOND_CONDITION, condition).execute(WatchId.FINISH)
                    .endWatch()
                .build();
        WatchAssert<String, WatchState, WatchId> watch =
                GraphAssert.assertThat(graph).watch(WatchState.WAITING);
        watch.hasPeer(TestDomain.KEY).hasRulesExactly(List.of(
                new WatchRuleExpectation<>(FIRST_CONDITION, WatchId.FINISH),
                new WatchRuleExpectation<>(SECOND_CONDITION, WatchId.FINISH)));
        assertThrows(GraphAssertionError.class, () -> watch.hasRulesExactly(List.of(
                new WatchRuleExpectation<>(SECOND_CONDITION, WatchId.FINISH),
                new WatchRuleExpectation<>(FIRST_CONDITION, WatchId.FINISH))));
        assertEquals(0, calls.get());
    }

    // --- peer --------------------------------------------------------------------------------------

    @Test
    void thePeerIsComparedAsAWholeKeyAndByValue() {
        WatchAssert<String, WatchState, WatchId> watch = watch(List.of(rule(READY_CONDITION, WatchId.FINISH)));
        assertSame(watch, watch.hasPeer(TestDomain.KEY));
        watch.hasPeer(MachineKey.of(Entity.class, State.class, Id.class));
        MachineKey<String, WatchState, WatchId> other =
                MachineKey.of(String.class, WatchState.class, WatchId.class);
        assertFailure(assertThrows(GraphAssertionError.class, () -> watch.hasPeer(other)),
                WATCH, Property.PEER, other, TestDomain.KEY);
        MachineKey<String, State, Id> sameStatesOtherEntity =
                MachineKey.of(String.class, State.class, Id.class);
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> watch.hasPeer(sameStatesOtherEntity)),
                WATCH, Property.PEER, sameStatesOtherEntity, TestDomain.KEY);
        MachineKey<Entity, State, WatchId> sameStatesOtherIdentifiers =
                MachineKey.of(Entity.class, State.class, WatchId.class);
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> watch.hasPeer(sameStatesOtherIdentifiers)),
                WATCH, Property.PEER, sameStatesOtherIdentifiers, TestDomain.KEY);
    }

    // --- rules -------------------------------------------------------------------------------------

    @Test
    void aRuleIsItsConditionNameAndTheIdentifierItExecutes() {
        List<WatchRuleExpectation<WatchId>> declared = List.of(rule(READY_CONDITION, WatchId.FINISH));
        WatchAssert<String, WatchState, WatchId> watch = watch(declared);
        assertSame(watch, watch.hasRulesExactly(declared));
        List<WatchRuleExpectation<WatchId>> wrongName = List.of(rule(new ConditionName("set"), WatchId.FINISH));
        assertFailure(assertThrows(GraphAssertionError.class, () -> watch.hasRulesExactly(wrongName)),
                WATCH, Property.RULES, wrongName, declared);
        List<WatchRuleExpectation<WatchId>> wrongTransition = List.of(rule(READY_CONDITION, WatchId.CANCEL));
        assertFailure(assertThrows(GraphAssertionError.class, () -> watch.hasRulesExactly(wrongTransition)),
                WATCH, Property.RULES, wrongTransition, declared);
    }

    /**
     * {@code FINISH} and {@code AGAIN} both reach {@code DONE}, so a rule that executes one is not
     * satisfied by the other: the identifier is what the rule names.
     */
    @Test
    void twoIdentifiersToTheSameDestinationAreStillTwoRules() {
        List<WatchRuleExpectation<WatchId>> declared = List.of(rule(READY_CONDITION, WatchId.FINISH));
        WatchAssert<String, WatchState, WatchId> watch = watch(declared);
        List<WatchRuleExpectation<WatchId>> parallel = List.of(rule(READY_CONDITION, WatchId.AGAIN));
        assertFailure(assertThrows(GraphAssertionError.class, () -> watch.hasRulesExactly(parallel)),
                WATCH, Property.RULES, parallel, declared);
    }

    @Test
    void everyRuleKeepsItsOwnIdentifier() {
        List<WatchRuleExpectation<WatchId>> declared =
                List.of(rule(FIRST_CONDITION, WatchId.FINISH), rule(SECOND_CONDITION, WatchId.CANCEL));
        WatchAssert<String, WatchState, WatchId> watch = watch(declared);
        watch.hasRulesExactly(declared);
        List<WatchRuleExpectation<WatchId>> swapped =
                List.of(rule(FIRST_CONDITION, WatchId.CANCEL), rule(SECOND_CONDITION, WatchId.FINISH));
        assertFailure(assertThrows(GraphAssertionError.class, () -> watch.hasRulesExactly(swapped)),
                WATCH, Property.RULES, swapped, declared);
        List<WatchRuleExpectation<WatchId>> flattened =
                List.of(rule(FIRST_CONDITION, WatchId.FINISH), rule(SECOND_CONDITION, WatchId.FINISH));
        assertFailure(assertThrows(GraphAssertionError.class, () -> watch.hasRulesExactly(flattened)),
                WATCH, Property.RULES, flattened, declared);
    }

    @Test
    void aMissingOrExtraRuleIsReportedAgainstTheDeclaredList() {
        List<WatchRuleExpectation<WatchId>> declared =
                List.of(rule(FIRST_CONDITION, WatchId.FINISH), rule(SECOND_CONDITION, WatchId.CANCEL));
        WatchAssert<String, WatchState, WatchId> watch = watch(declared);
        List<WatchRuleExpectation<WatchId>> missing = List.of(rule(FIRST_CONDITION, WatchId.FINISH));
        assertFailure(assertThrows(GraphAssertionError.class, () -> watch.hasRulesExactly(missing)),
                WATCH, Property.RULES, missing, declared);
        List<WatchRuleExpectation<WatchId>> extra = List.of(rule(FIRST_CONDITION, WatchId.FINISH),
                rule(SECOND_CONDITION, WatchId.CANCEL), rule(new ConditionName("third"), WatchId.FINISH));
        assertFailure(assertThrows(GraphAssertionError.class, () -> watch.hasRulesExactly(extra)),
                WATCH, Property.RULES, extra, declared);
        assertFailure(assertThrows(GraphAssertionError.class, () -> watch.hasRulesExactly(List.of())),
                WATCH, Property.RULES, List.of(), declared);
    }

    @Test
    void twoRulesThatLookAlikeAreStillTwoRules() {
        List<WatchRuleExpectation<WatchId>> declared =
                List.of(rule(READY_CONDITION, WatchId.FINISH), rule(READY_CONDITION, WatchId.FINISH));
        WatchAssert<String, WatchState, WatchId> watch = watch(declared);
        watch.hasRulesExactly(declared);
        List<WatchRuleExpectation<WatchId>> once = List.of(rule(READY_CONDITION, WatchId.FINISH));
        assertFailure(assertThrows(GraphAssertionError.class, () -> watch.hasRulesExactly(once)),
                WATCH, Property.RULES, once, declared);
    }

    // --- absence and arguments ---------------------------------------------------------------------

    @Test
    void aStateThatDeclaresNoWatchHasNoSubject() {
        WatchAssert<String, WatchState, WatchId> watch = GraphAssert
                .assertThat(watchGraph(List.of(rule(READY_CONDITION, WatchId.FINISH))))
                .watch(WatchState.DONE);
        Context context = Context.graph(String.class, WatchState.class).watch(WatchState.DONE);
        assertFailure(assertThrows(GraphAssertionError.class, () -> watch.hasPeer(TestDomain.KEY)),
                context, Property.PEER, TestDomain.KEY, null);
        List<WatchRuleExpectation<WatchId>> expected = List.of(rule(READY_CONDITION, WatchId.FINISH));
        assertFailure(assertThrows(GraphAssertionError.class, () -> watch.hasRulesExactly(expected)),
                context, Property.RULES, expected, null);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void aStateOfAForeignEnumIsRejectedBeforeTheWatchIsRead() {
        GraphAssert raw = GraphAssert.assertThat(watchGraph(List.of(rule(READY_CONDITION, WatchId.FINISH))));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> raw.watch(Foreign.OTHER));
        assertTrue(error.getMessage().startsWith(ArgumentError.FOREIGN_STATE.message()), error.getMessage());
    }

    @Test
    void aNullRequiredArgumentIsAnArgumentErrorNotAnAssertionFailure() {
        GraphAssert<String, WatchState, WatchId> graph =
                GraphAssert.assertThat(watchGraph(List.of(rule(READY_CONDITION, WatchId.FINISH))));
        assertEquals(ArgumentError.NULL_STATE.message(), assertThrows(NullPointerException.class,
                () -> graph.watch(null)).getMessage());
        WatchAssert<String, WatchState, WatchId> watch = graph.watch(WatchState.WAITING);
        assertEquals(ArgumentError.NULL_EXPECTED.message(), assertThrows(NullPointerException.class,
                () -> watch.hasPeer(null)).getMessage());
        assertEquals(ArgumentError.NULL_EXPECTED.message(), assertThrows(NullPointerException.class,
                () -> watch.hasRulesExactly(null)).getMessage());
        assertThrows(NullPointerException.class,
                () -> watch.hasRulesExactly(Arrays.asList(rule(READY_CONDITION, WatchId.FINISH), null)));
        assertEquals(ArgumentError.NULL_CONDITION.message(), assertThrows(NullPointerException.class,
                () -> new WatchRuleExpectation<>(null, WatchId.FINISH)).getMessage());
        assertEquals(ArgumentError.NULL_TRANSITION.message(), assertThrows(NullPointerException.class,
                () -> new WatchRuleExpectation<WatchId>(READY_CONDITION, null)).getMessage());
    }

    // --- one null-subject case per expectation method -----------------------------------------------

    @Test
    void nullDefinitionFailsHasPeerWithContext() {
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> nullWatch().hasPeer(TestDomain.KEY)),
                Context.GRAPH.watch(WatchState.WAITING), Property.PEER, TestDomain.KEY, null);
    }

    @Test
    void nullDefinitionFailsHasRulesExactlyWithContext() {
        List<WatchRuleExpectation<WatchId>> expected = List.of(rule(READY_CONDITION, WatchId.FINISH));
        assertFailure(assertThrows(GraphAssertionError.class,
                        () -> nullWatch().hasRulesExactly(expected)),
                Context.GRAPH.watch(WatchState.WAITING), Property.RULES, expected, null);
    }

    // --- helpers -----------------------------------------------------------------------------------

    private static WatchRuleExpectation<WatchId> rule(ConditionName condition, WatchId transition) {
        return new WatchRuleExpectation<>(condition, transition);
    }

    private static WatchAssert<String, WatchState, WatchId> watch(
            List<WatchRuleExpectation<WatchId>> rules) {
        return GraphAssert.assertThat(watchGraph(rules)).watch(WatchState.WAITING);
    }

    private static WatchAssert<String, WatchState, WatchId> nullWatch() {
        return GraphAssert.<String, WatchState, WatchId>assertThat(null).watch(WatchState.WAITING);
    }

    /** Declares one watch rule per expectation, with a condition that fails the test if it is ever run. */
    private static GraphDefinition<String, WatchState, WatchId> watchGraph(
            List<WatchRuleExpectation<WatchId>> rules) {
        WatchCondition<String, Entity, State, Id> condition = (owner, peers, view) -> {
            throw new AssertionError(Reason.CONDITION_RAN.text());
        };
        WatchBuilder<String, WatchState, WatchId, Entity, State, Id> watch = base()
                .watch(WatchState.WAITING, TestDomain.KEY, owner -> List.<Entity>of(),
                        peer -> Optional.of(EntityId.OWNER.text()));
        for (WatchRuleExpectation<WatchId> rule : rules) {
            watch = watch.when(rule.condition(), condition).execute(rule.transition());
        }
        return watch.endWatch().build();
    }

    /** {@code FINISH} and {@code AGAIN} are parallel edges: same endpoints, different identifiers. */
    private static GraphBuilder<String, WatchState, WatchId> base() {
        return StateGraph.define(MachineKey.of(String.class, WatchState.class, WatchId.class))
                .initial(WatchState.WAITING)
                .terminal(WatchState.DONE).terminal(WatchState.CANCELLED)
                .statePolicy(WatchState.WAITING, Policy.UNREAD.text())
                .transition(WatchId.FINISH, WatchState.WAITING, WatchState.DONE).endTransition()
                .transition(WatchId.AGAIN, WatchState.WAITING, WatchState.DONE).endTransition()
                .transition(WatchId.CANCEL, WatchState.WAITING, WatchState.CANCELLED).endTransition();
    }
}
