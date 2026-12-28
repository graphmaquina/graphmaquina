package consumer;

import static consumer.SnapshotChanges.FALSE;
import static consumer.SnapshotChanges.HEADER;
import static consumer.SnapshotChanges.TRUE;
import static consumer.SnapshotChanges.added;
import static consumer.SnapshotChanges.change;
import static consumer.SnapshotChanges.diff;
import static consumer.SnapshotChanges.path;
import static consumer.SnapshotChanges.removed;
import static consumer.SnapshotChanges.render;
import static io.github.graphmaquina.test.fixtures.CallbackNames.ADVANCE_ACTION;
import static io.github.graphmaquina.test.fixtures.CallbackNames.AUDIT_HOOK;
import static io.github.graphmaquina.test.fixtures.CallbackNames.FIRST_GUARD;
import static io.github.graphmaquina.test.fixtures.CallbackNames.PREPARE_ACTION;
import static io.github.graphmaquina.test.fixtures.CallbackNames.PUBLISH_ACTION;
import static io.github.graphmaquina.test.fixtures.CallbackNames.QUOTA_GUARD;
import static io.github.graphmaquina.test.fixtures.CallbackNames.READY_CONDITION;
import static io.github.graphmaquina.test.fixtures.CallbackNames.SECOND_GUARD;
import static io.github.graphmaquina.test.fixtures.CallbackNames.STALLED_CONDITION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.RecoveryRule;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.name.HookName;
import io.github.graphmaquina.test.fixtures.AutomaticDomain;
import io.github.graphmaquina.test.fixtures.Policy;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.Flow;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.InvalidResponseException;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.ProviderRejectedException;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.Move;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.PublicationFailures;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.ServiceUnavailableException;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.Step;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.TicketChange;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.TicketState;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.Verdict;
import io.github.graphmaquina.test.fixtures.TerminalText;
import io.github.graphmaquina.test.fixtures.TestDomain;
import io.github.graphmaquina.test.snapshot.GraphDiff;
import io.github.graphmaquina.test.snapshot.GraphSnapshot;
import io.github.graphmaquina.test.snapshot.SnapshotPath;
import java.io.IOException;
import java.time.Duration;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * Contract of the versioned structural snapshot: which fields a capture carries, which order they keep,
 * and how they survive the line format. The format is pinned character by character on the smallest
 * fixture, because every golden and every future diff is read against it.
 *
 * <p>The snapshot records the declared edges under {@code /transitions/<from>/<id>} and the rejection policies
 * under {@code /policies/<state>}; there is no path for an edge that was never declared. An edge's recovery
 * rules are recorded under its {@code recoveries} path, indexed in declaration order, only when it declares some,
 * and the sub-machine bound to a state under {@code /submachines/<state>}.
 */
class GraphSnapshotTest {

    private static final String MINIMAL = """
            graphmaquina-snapshot-v1
            /catalog/0\tCLOSE
            /catalog/1\tREOPEN
            /catalog/count\t2
            /hasAsync\tfalse
            /initial\tOPEN
            /machine/entity\tjava.lang.String
            /machine/states\tio.github.graphmaquina.test.fixtures.SnapshotGraphs$Flow
            /machine/transitions\tio.github.graphmaquina.test.fixtures.SnapshotGraphs$Gate
            /policies/CLOSED/otherwise\tterminal state CLOSED accepts no transitions
            /policies/OPEN/otherwise\tSTAY_PUT
            /states/0\tOPEN
            /states/1\tCLOSED
            /states/count\t2
            /terminals/CLOSED\ttrue
            /transitions/OPEN/CLOSE/failsOn/count\t0
            /transitions/OPEN/CLOSE/guards/count\t0
            /transitions/OPEN/CLOSE/kind\tMOVE
            /transitions/OPEN/CLOSE/to\tCLOSED
            """;

    private static final SnapshotPath PUBLISH = path("/transitions/READY/PUBLISH");

    /** What stands between the path of an edge and the index of one of its recovery rules. */
    private static final String RECOVERIES = "/recoveries/";

    /** The capture of {@code TestDomain}, which declares no rule: the very text of {@code contracts/simple.graph}. */
    private static final String SIMPLE = """
            graphmaquina-snapshot-v1
            /catalog/0\tPREPARE
            /catalog/1\tRECOVER
            /catalog/2\tFINISH
            /catalog/3\tABANDON
            /catalog/count\t4
            /hasAsync\ttrue
            /initial\tNEW
            /machine/entity\tio.github.graphmaquina.test.fixtures.TestDomain$Entity
            /machine/states\tio.github.graphmaquina.test.fixtures.TestDomain$State
            /machine/transitions\tio.github.graphmaquina.test.fixtures.TestDomain$Id
            /policies/DONE/otherwise\tterminal state DONE accepts no transitions
            /policies/FAILED/otherwise\tterminal state FAILED accepts no transitions
            /policies/NEW/otherwise\tPREPARE_FIRST
            /policies/READY/otherwise\tFINISH_ONLY
            /states/0\tNEW
            /states/1\tREADY
            /states/2\tDONE
            /states/3\tFAILED
            /states/count\t4
            /terminals/DONE\ttrue
            /terminals/FAILED\ttrue
            /transitions/NEW/PREPARE/action/async\ttrue
            /transitions/NEW/PREPARE/action/name\tprepare
            /transitions/NEW/PREPARE/afterCommit\taudit
            /transitions/NEW/PREPARE/failsOn/0\tjava.io.IOException
            /transitions/NEW/PREPARE/failsOn/count\t1
            /transitions/NEW/PREPARE/guards/0/async\tfalse
            /transitions/NEW/PREPARE/guards/0/name\tfirst
            /transitions/NEW/PREPARE/guards/1/async\tfalse
            /transitions/NEW/PREPARE/guards/1/name\tsecond
            /transitions/NEW/PREPARE/guards/count\t2
            /transitions/NEW/PREPARE/kind\tACTION
            /transitions/NEW/PREPARE/onFailure\tRECOVER
            /transitions/NEW/PREPARE/timeout\tPT1S
            /transitions/NEW/PREPARE/to\tREADY
            /transitions/NEW/RECOVER/failsOn/count\t0
            /transitions/NEW/RECOVER/guards/count\t0
            /transitions/NEW/RECOVER/kind\tMOVE
            /transitions/NEW/RECOVER/to\tFAILED
            /transitions/READY/FINISH/failsOn/count\t0
            /transitions/READY/FINISH/guards/count\t0
            /transitions/READY/FINISH/kind\tMOVE
            /transitions/READY/FINISH/to\tDONE
            """;

    /** What a snapshot records of an edge or of one of its recovery rules, each by the end of its path. */
    @RequiredArgsConstructor
    private enum Field {

        ACTION_ASYNC("/action/async"),
        ACTION_NAME("/action/name"),
        FAILS_ON_COUNT("/failsOn/count"),
        GUARD_COUNT("/guards/count"),
        KIND("/kind"),
        RECOVERY_COUNT("/recoveries/count"),
        TO("/to"),
        TRANSITION("/transition");

        private final String pathEnd;

        /** The path of this field of {@code owner}, an edge or a rule. */
        SnapshotPath of(SnapshotPath owner) {
            return path(owner + pathEnd);
        }
    }

    // --- what a capture carries ---------------------------------------------------------------------

    @Test
    void captureCarriesEveryPropertyOfAnActionEdge() {
        GraphSnapshot snapshot = GraphSnapshot.capture(TestDomain.graph(Duration.ofSeconds(1)));
        Map<SnapshotPath, String> expected = new LinkedHashMap<>();
        expected.put(path("/transitions/NEW/PREPARE/action/async"), TRUE);
        expected.put(path("/transitions/NEW/PREPARE/action/name"), PREPARE_ACTION.value());
        expected.put(path("/transitions/NEW/PREPARE/afterCommit"), AUDIT_HOOK.value());
        expected.put(path("/transitions/NEW/PREPARE/failsOn/0"), IOException.class.getName());
        expected.put(path("/transitions/NEW/PREPARE/failsOn/count"), count(1));
        expected.put(path("/transitions/NEW/PREPARE/guards/0/async"), FALSE);
        expected.put(path("/transitions/NEW/PREPARE/guards/0/name"), FIRST_GUARD.value());
        expected.put(path("/transitions/NEW/PREPARE/guards/1/async"), FALSE);
        expected.put(path("/transitions/NEW/PREPARE/guards/1/name"), SECOND_GUARD.value());
        expected.put(path("/transitions/NEW/PREPARE/guards/count"), count(2));
        expected.put(path("/transitions/NEW/PREPARE/kind"), TransitionKind.ACTION.name());
        expected.put(path("/transitions/NEW/PREPARE/onFailure"), TestDomain.Id.RECOVER.name());
        expected.put(path("/transitions/NEW/PREPARE/timeout"), Duration.ofSeconds(1).toString());
        expected.put(path("/transitions/NEW/PREPARE/to"), TestDomain.State.READY.name());
        assertEquals(expected, under(snapshot, "/transitions/NEW/PREPARE/"));
        assertEquals(TestDomain.Entity.class.getName(),
                snapshot.fieldTexts().get(new SnapshotPath("/machine/entity")));
        assertEquals(TestDomain.State.class.getName(),
                snapshot.fieldTexts().get(new SnapshotPath("/machine/states")));
        assertEquals(TestDomain.Id.class.getName(),
                snapshot.fieldTexts().get(new SnapshotPath("/machine/transitions")));
        assertEquals(TRUE, snapshot.fieldTexts().get(new SnapshotPath("/hasAsync")));
    }

    @Test
    void anEdgeWithoutAnActionCarriesNoActionField() {
        GraphSnapshot snapshot = GraphSnapshot.capture(TestDomain.graph(Duration.ofSeconds(1)));
        Map<SnapshotPath, String> expected = new LinkedHashMap<>();
        expected.put(path("/transitions/NEW/RECOVER/failsOn/count"), count(0));
        expected.put(path("/transitions/NEW/RECOVER/guards/count"), count(0));
        expected.put(path("/transitions/NEW/RECOVER/kind"), TransitionKind.MOVE.name());
        expected.put(path("/transitions/NEW/RECOVER/to"), TestDomain.State.FAILED.name());
        assertEquals(expected, under(snapshot, "/transitions/NEW/RECOVER/"));
    }

    /** Absence has no path: what a graph does not declare is simply not in the capture. */
    @Test
    void anIdentifierWithoutAnEdgeCarriesNoPathAtAll() {
        GraphSnapshot snapshot = GraphSnapshot.capture(TestDomain.graph(Duration.ofSeconds(1)));
        assertEquals(Map.of(), under(snapshot, "/transitions/NEW/ABANDON/"));
        assertEquals(Map.of(), under(snapshot, "/transitions/READY/PREPARE/"));
        assertEquals(Map.of(), under(snapshot, "/transitions/DONE/"));
        assertEquals(TestDomain.Id.ABANDON.name(), snapshot.fieldTexts().get(new SnapshotPath("/catalog/3")));
    }

    @Test
    void everyStateCarriesItsRejectionPolicy() {
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.variant().build());
        Map<SnapshotPath, String> expected = new LinkedHashMap<>();
        expected.put(path("/policies/DONE/otherwise"), TerminalText.DONE.text());
        expected.put(path("/policies/FAILED/otherwise"), TerminalText.FAILED.text());
        expected.put(path("/policies/NEW/otherwise"), Policy.PREPARE_FIRST.name());
        expected.put(path("/policies/READY/otherwise"), Policy.ONLY_PREPARE.name());
        expected.put(path("/policies/READY/rejects/PREPARE"), Policy.PREPARE_BELONGS_TO_NEW.name());
        assertEquals(expected, under(snapshot, "/policies/"));
    }

    /**
     * What a constant says may change without a snapshot of the graph changing with it. A terminal state without a
     * policy has no constant to name, so the text the library gives it is what is recorded.
     */
    @Test
    void aDeclaredReasonIsRecordedByItsNameAndAGeneratedOneByItsText() {
        String snapshot = GraphSnapshot.capture(StateGraph.define(TestDomain.KEY).initial(TestDomain.State.NEW)
                .terminal(TestDomain.State.DONE).terminal(TestDomain.State.FAILED)
                .statePolicy(TestDomain.State.NEW, Spoken.PREPARE_FIRST)
                .reject(TestDomain.State.NEW, TestDomain.Id.FINISH, Spoken.MOVES_ON)
                .statePolicy(TestDomain.State.READY, Spoken.MOVES_ON)
                .transition(TestDomain.Id.PREPARE, TestDomain.State.NEW, TestDomain.State.READY).endTransition()
                .transition(TestDomain.Id.FINISH, TestDomain.State.READY, TestDomain.State.DONE).endTransition()
                .transition(TestDomain.Id.ABANDON, TestDomain.State.READY, TestDomain.State.FAILED).endTransition()
                .build()).serialize();
        assertEquals("""
                /policies/DONE/otherwise\tterminal state DONE accepts no transitions
                /policies/FAILED/otherwise\tterminal state FAILED accepts no transitions
                /policies/NEW/otherwise\tPREPARE_FIRST
                /policies/NEW/rejects/FINISH\tMOVES_ON
                /policies/READY/otherwise\tMOVES_ON
                """, snapshot.lines().filter((String line) -> line.startsWith("/policies/"))
                        .collect(Collectors.joining("\n", "", "\n")));
        assertTrue(snapshot.startsWith("graphmaquina-snapshot-v1\n"), snapshot);
    }

    @Test
    void watchesCarryTheirPeerAndTheirRulesInOrder() {
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.variant().build());
        Map<SnapshotPath, String> expected = new LinkedHashMap<>();
        expected.put(path("/watches/READY/peer/entity"), Date.class.getName());
        expected.put(path("/watches/READY/peer/states"),
                TestDomain.State.class.getName());
        expected.put(path("/watches/READY/peer/transitions"),
                TestDomain.Id.class.getName());
        expected.put(path("/watches/READY/rules/0/condition"), READY_CONDITION.value());
        expected.put(path("/watches/READY/rules/0/transition"), SnapshotGraphs.Id.FINISH.name());
        expected.put(path("/watches/READY/rules/1/condition"), STALLED_CONDITION.value());
        expected.put(path("/watches/READY/rules/1/transition"), SnapshotGraphs.Id.ABANDON.name());
        expected.put(path("/watches/READY/rules/count"), count(2));
        assertEquals(expected, under(snapshot, "/watches/"));
    }

    @Test
    void anOnAdvanceGraphRecordsItsChain() {
        GraphSnapshot onAdvance = GraphSnapshot.capture(AutomaticDomain.onAdvanceGraph());
        assertEquals(AutomaticChain.ON_ADVANCE.name(), onAdvance.fieldTexts().get(new SnapshotPath("/automaticChain")));
        GraphSnapshot afterCommit = GraphSnapshot.capture(AutomaticDomain.graph());
        assertFalse(afterCommit.fieldTexts().containsKey(new SnapshotPath("/automaticChain")));
        assertEquals("/automaticChain: expected <absent> but was \"ON_ADVANCE\"\n",
                GraphDiff.compare(afterCommit, onAdvance).render());
        assertEquals(afterCommit.fieldTexts().size() + 1, onAdvance.fieldTexts().size());
    }

    @Test
    void capturingNeverRunsACallbackOfTheGraph() {
        // Every action, guard, hook and condition of the fixture throws AssertionError when invoked.
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.variant().build());
        assertEquals(PREPARE_ACTION.value(),
                snapshot.fieldTexts().get(new SnapshotPath("/transitions/NEW/PREPARE/action/name")));
    }

    @Test
    void aSynchronousActionIsRecordedAsSuchAndLeavesTheGraphSynchronous() {
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.cycleGraph(Step.A));
        assertEquals(TransitionKind.ACTION.name(),
                snapshot.fieldTexts().get(new SnapshotPath("/transitions/A/ADVANCE/kind")));
        assertEquals(ADVANCE_ACTION.value(),
                snapshot.fieldTexts().get(new SnapshotPath("/transitions/A/ADVANCE/action/name")));
        assertEquals(FALSE, snapshot.fieldTexts().get(new SnapshotPath("/transitions/A/ADVANCE/action/async")));
        assertEquals(FALSE, snapshot.fieldTexts().get(new SnapshotPath("/hasAsync")));
    }

    @Test
    void anAsynchronousGuardLeavesTheSynchronousActionSynchronous() {
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.asyncGuardGraph());
        Map<SnapshotPath, String> expected = new LinkedHashMap<>();
        expected.put(path("/transitions/A/ADVANCE/action/async"), FALSE);
        expected.put(path("/transitions/A/ADVANCE/action/name"), ADVANCE_ACTION.value());
        expected.put(path("/transitions/A/ADVANCE/failsOn/count"), count(0));
        expected.put(path("/transitions/A/ADVANCE/guards/0/async"), TRUE);
        expected.put(path("/transitions/A/ADVANCE/guards/0/name"), QUOTA_GUARD.value());
        expected.put(path("/transitions/A/ADVANCE/guards/count"), count(1));
        expected.put(path("/transitions/A/ADVANCE/kind"), TransitionKind.ACTION.name());
        expected.put(path("/transitions/A/ADVANCE/to"), Step.B.name());
        assertEquals(expected, under(snapshot, "/transitions/A/ADVANCE/"));
        assertEquals(TRUE, snapshot.fieldTexts().get(new SnapshotPath("/hasAsync")));
    }

    @Test
    void theStatesKeepTheirDeclarationOrderAndTheTerminalsAreFlagged() {
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.branchGraph(true));
        assertEquals(Step.A.name(), snapshot.fieldTexts().get(new SnapshotPath("/states/0")));
        assertEquals(Step.B.name(), snapshot.fieldTexts().get(new SnapshotPath("/states/1")));
        assertEquals(Step.C.name(), snapshot.fieldTexts().get(new SnapshotPath("/states/2")));
        assertEquals("3", snapshot.fieldTexts().get(new SnapshotPath("/states/count")));
        assertEquals(Map.of(path("/terminals/B"), TRUE, path("/terminals/C"), TRUE),
                under(snapshot, "/terminals/"));
        assertEquals(Step.A.name(), snapshot.fieldTexts().get(new SnapshotPath("/initial")));
    }

    @Test
    void theCatalogueKeepsTheOrdinalOrderOfTheIdentifierEnum() {
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.branchGraph(true));
        Map<SnapshotPath, String> expected = new LinkedHashMap<>();
        expected.put(path("/catalog/0"), Move.ADVANCE.name());
        expected.put(path("/catalog/1"), Move.BACK.name());
        expected.put(path("/catalog/2"), Move.SKIP.name());
        expected.put(path("/catalog/count"), count(3));
        assertEquals(expected, under(snapshot, "/catalog/"));
    }

    /** Two identifiers leave the same state and the snapshot keeps both, because it keys by identifier and origin. */
    @Test
    void twoIdentifiersLeavingTheSameStateAreTwoEntries() {
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.variant().build());
        assertEquals(SnapshotGraphs.State.READY.name(),
                snapshot.fieldTexts().get(new SnapshotPath("/transitions/NEW/PREPARE/to")));
        assertEquals(SnapshotGraphs.State.DONE.name(),
                snapshot.fieldTexts().get(new SnapshotPath("/transitions/NEW/FINISH/to")));
        assertEquals(SnapshotGraphs.State.DONE.name(),
                snapshot.fieldTexts().get(new SnapshotPath("/transitions/READY/FINISH/to")));
    }

    // --- recovery rules ---------------------------------------------------------------------------------

    /**
     * Each rule records its kind, its recovery identifier and its throwable types with their count, indexed in
     * declaration order, under the edge that declares it; the edge also records how many rules it has, and no
     * other edge records any.
     */
    @Test
    void theRulesOfAnEdgeAreRecordedWithTheirCountsInDeclarationOrder() {
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.publication().build());
        Map<SnapshotPath, String> expected = new LinkedHashMap<>();
        expected.put(Field.ACTION_ASYNC.of(PUBLISH), FALSE);
        expected.put(Field.ACTION_NAME.of(PUBLISH), PUBLISH_ACTION.value());
        expected.put(path(PUBLISH + "/failsOn/0"), InvalidResponseException.class.getName());
        expected.put(Field.FAILS_ON_COUNT.of(PUBLISH), count(1));
        expected.put(Field.GUARD_COUNT.of(PUBLISH), count(0));
        expected.put(Field.KIND.of(PUBLISH), TransitionKind.ACTION.name());
        expected.put(path(PUBLISH + "/onFailure"), TicketChange.MARK_INTEGRATION_FAILED.name());
        expected.put(path(PUBLISH + "/recoveries/0/failsOn/0"), ServiceUnavailableException.class.getName());
        expected.put(Field.FAILS_ON_COUNT.of(rule(PUBLISH, 0)), count(1));
        expected.put(Field.KIND.of(rule(PUBLISH, 0)), PublicationFailures.Unavailable.class.getName());
        expected.put(Field.TRANSITION.of(rule(PUBLISH, 0)), TicketChange.SCHEDULE_RETRY.name());
        expected.put(path(PUBLISH + "/recoveries/1/failsOn/0"), ProviderRejectedException.class.getName());
        expected.put(Field.FAILS_ON_COUNT.of(rule(PUBLISH, 1)), count(1));
        expected.put(Field.KIND.of(rule(PUBLISH, 1)), PublicationFailures.Rejected.class.getName());
        expected.put(Field.TRANSITION.of(rule(PUBLISH, 1)), TicketChange.RECORD_REJECTION.name());
        expected.put(Field.RECOVERY_COUNT.of(PUBLISH), count(2));
        expected.put(Field.TO.of(PUBLISH), TicketState.PUBLISHED.name());
        assertEquals(expected, under(snapshot, PUBLISH + "/"));
        assertEquals(List.copyOf(expected.keySet()), List.copyOf(under(snapshot, PUBLISH + "/").keySet()));
        assertTrue(snapshot.fieldTexts().keySet().stream()
                        .filter((SnapshotPath path) -> path.value().contains(RECOVERIES))
                        .allMatch((SnapshotPath path) -> path.value().startsWith(PUBLISH + RECOVERIES)),
                snapshot.serialize());
    }

    @Test
    void theKindOfARuleIsOneChange() {
        assertEquals(List.of(change(path(PUBLISH + "/recoveries/0/kind"),
                        PublicationFailures.Unavailable.class.getName())
                        .to(PublicationFailures.Throttled.class.getName())),
                diff(SnapshotGraphs.publication().build(), firstRule(new RecoveryRule<>(
                        PublicationFailures.Throttled.class, TicketChange.SCHEDULE_RETRY,
                        List.of(ServiceUnavailableException.class), false))));
    }

    @Test
    void theRecoveryIdentifierOfARuleIsOneChange() {
        assertEquals(List.of(change(path(PUBLISH + "/recoveries/0/transition"), TicketChange.SCHEDULE_RETRY.name())
                        .to(TicketChange.MARK_INTEGRATION_FAILED.name())),
                diff(SnapshotGraphs.publication().build(), firstRule(new RecoveryRule<>(
                        PublicationFailures.Unavailable.class, TicketChange.MARK_INTEGRATION_FAILED,
                        List.of(ServiceUnavailableException.class), false))));
    }

    /**
     * The throwable types of a rule are in the snapshot and not in the diagram: replacing one is one change while
     * the two renderings are identical, adding one adds its index and moves the count, and a rule without types
     * still records a count of zero.
     */
    @Test
    void theThrowableTypesOfARuleDifferWhileTheDiagramIsIdentical() {
        GraphDefinition<String, TicketState, TicketChange> before = SnapshotGraphs.publication().build();
        GraphDefinition<String, TicketState, TicketChange> replaced = firstRule(new RecoveryRule<>(
                PublicationFailures.Unavailable.class, TicketChange.SCHEDULE_RETRY,
                List.of(TimeoutException.class), false));
        assertEquals(render(before), render(replaced), "a rule's throwable type must not be drawn");
        assertEquals(List.of(change(path(PUBLISH + "/recoveries/0/failsOn/0"),
                        ServiceUnavailableException.class.getName())
                        .to(TimeoutException.class.getName())),
                diff(before, replaced));
        assertEquals(List.of(added(path(PUBLISH + "/recoveries/0/failsOn/1"), TimeoutException.class.getName()),
                        change(path(PUBLISH + "/recoveries/0/failsOn/count"), count(1)).to(count(2))),
                diff(before, firstRule(new RecoveryRule<>(PublicationFailures.Unavailable.class,
                        TicketChange.SCHEDULE_RETRY,
                        List.of(ServiceUnavailableException.class, TimeoutException.class), false))));
        assertEquals(List.of(removed(path(PUBLISH + "/recoveries/0/failsOn/0"),
                                ServiceUnavailableException.class.getName()),
                        change(path(PUBLISH + "/recoveries/0/failsOn/count"), count(1)).to(count(0))),
                diff(before, firstRule(new RecoveryRule<>(PublicationFailures.Unavailable.class,
                        TicketChange.SCHEDULE_RETRY, List.of(), false))));
    }

    /** The path of the recovery rule of {@code edge} at {@code index}. */
    private static SnapshotPath rule(SnapshotPath edge, int index) {
        return path(edge + RECOVERIES + index);
    }

    /** What a snapshot records of {@code edge}, an edge that publishes with no guard, failure route or rule. */
    private static Map<SnapshotPath, String> publishingEdge(SnapshotPath edge) {
        Map<SnapshotPath, String> expected = new LinkedHashMap<>();
        expected.put(Field.ACTION_ASYNC.of(edge), FALSE);
        expected.put(Field.ACTION_NAME.of(edge), PUBLISH_ACTION.value());
        expected.put(Field.FAILS_ON_COUNT.of(edge), count(0));
        expected.put(Field.GUARD_COUNT.of(edge), count(0));
        expected.put(Field.KIND.of(edge), TransitionKind.ACTION.name());
        expected.put(Field.TO.of(edge), TicketState.PUBLISHED.name());
        return expected;
    }

    /**
     * PUBLISH leaves READY with two rules, RETRY_PENDING with one rule that lists no throwable type, and
     * INTEGRATION_FAILED with none: each origin records its own rules under its own path, and the edge without
     * rules records no recoveries path at all.
     */
    @Test
    void eachOriginOfAnIdentifierRecordsOnlyItsOwnRules() {
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.publication().republished(true).build());
        SnapshotPath retry = path("/transitions/RETRY_PENDING/PUBLISH");
        Map<SnapshotPath, String> expectedRetry = publishingEdge(retry);
        expectedRetry.put(Field.FAILS_ON_COUNT.of(rule(retry, 0)), count(0));
        expectedRetry.put(Field.KIND.of(rule(retry, 0)), PublicationFailures.Rejected.class.getName());
        expectedRetry.put(Field.TRANSITION.of(rule(retry, 0)), TicketChange.RECORD_REJECTION.name());
        expectedRetry.put(Field.RECOVERY_COUNT.of(retry), count(1));
        assertEquals(expectedRetry, under(snapshot, retry + "/"));
        SnapshotPath failed = path("/transitions/INTEGRATION_FAILED/PUBLISH");
        Map<SnapshotPath, String> expectedFailed = publishingEdge(failed);
        assertEquals(expectedFailed, under(snapshot, failed + "/"));
        assertEquals(under(GraphSnapshot.capture(SnapshotGraphs.publication().build()), PUBLISH + "/"),
                under(snapshot, PUBLISH + "/"));
    }

    /**
     * Review focus 4: the order of the rules routes nothing, but the snapshot keeps it, so the same two rules
     * declared the other way round differ at the index paths of both rules and nowhere else.
     */
    @Test
    void reorderedRulesDifferAtTheirIndexPathsOnly() {
        assertEquals(List.of(
                        change(path(PUBLISH + "/recoveries/0/failsOn/0"), ServiceUnavailableException.class.getName())
                                .to(ProviderRejectedException.class.getName()),
                        change(path(PUBLISH + "/recoveries/0/kind"), PublicationFailures.Unavailable.class.getName())
                                .to(PublicationFailures.Rejected.class.getName()),
                        change(path(PUBLISH + "/recoveries/0/transition"), TicketChange.SCHEDULE_RETRY.name())
                                .to(TicketChange.RECORD_REJECTION.name()),
                        change(path(PUBLISH + "/recoveries/1/failsOn/0"), ProviderRejectedException.class.getName())
                                .to(ServiceUnavailableException.class.getName()),
                        change(path(PUBLISH + "/recoveries/1/kind"), PublicationFailures.Rejected.class.getName())
                                .to(PublicationFailures.Unavailable.class.getName()),
                        change(path(PUBLISH + "/recoveries/1/transition"), TicketChange.RECORD_REJECTION.name())
                                .to(TicketChange.SCHEDULE_RETRY.name())),
                diff(SnapshotGraphs.publication().build(), SnapshotGraphs.publication()
                        .rules(List.of(SnapshotGraphs.REJECTED_RULE, SnapshotGraphs.UNAVAILABLE_RULE)).build()));
    }

    /**
     * An edge without rules records no recoveries path, not even a count of zero: an action edge with guards, a
     * timeout, a fallback, a failsOn and a hook still serializes to exactly this text, and neither does the
     * publication machine record any once its rules are taken away.
     */
    @Test
    void anEdgeWithoutRulesSerializesWithoutAnyRecoveriesPath() {
        assertEquals(SIMPLE, GraphSnapshot.capture(TestDomain.graph(Duration.ofSeconds(1))).serialize());
        GraphSnapshot withoutRules = GraphSnapshot.capture(SnapshotGraphs.publication().rules(List.of()).build());
        assertTrue(withoutRules.fieldTexts().keySet().stream()
                        .noneMatch((SnapshotPath path) -> path.value().contains("/recoveries")),
                withoutRules.serialize());
    }

    // --- sub-machines ------------------------------------------------------------------------------------

    /**
     * A sub-machine records its child machine as a watch records its peer, and the identifier each terminal state of
     * the child exits through. Its lookups never run, and a graph without a sub-machine has no such path at all.
     */
    @Test
    void aSubmachineCarriesItsChildMachineAndTheExitOfEachTerminalState() {
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.submachineGraph(Verdict.DROP));
        Map<SnapshotPath, String> expected = new LinkedHashMap<>();
        expected.put(path("/submachines/REVIEW/child/entity"), String.class.getName());
        expected.put(path("/submachines/REVIEW/child/states"), Step.class.getName());
        expected.put(path("/submachines/REVIEW/child/transitions"), Move.class.getName());
        expected.put(path("/submachines/REVIEW/exits/B"), Verdict.ACCEPT.name());
        expected.put(path("/submachines/REVIEW/exits/C"), Verdict.DROP.name());
        assertEquals(expected, under(snapshot, "/submachines/"));
        assertEquals(Map.of(), under(GraphSnapshot.capture(SnapshotGraphs.variant().build()), "/submachines/"));
    }

    /** Mapping one terminal state to another identifier differs at that exit's path and nowhere else. */
    @Test
    void theExitOfOneTerminalStateIsOneChange() {
        assertEquals(List.of(
                        change(path("/submachines/REVIEW/exits/C"), Verdict.DROP.name()).to(Verdict.ACCEPT.name())),
                diff(SnapshotGraphs.submachineGraph(Verdict.DROP), SnapshotGraphs.submachineGraph(Verdict.ACCEPT)));
    }

    /**
     * A sub-machine is recorded by its child's key and exits alone: two parents over children of the same key whose
     * own graphs differ capture the same snapshot, and only the snapshots of the children tell them apart.
     */
    @Test
    void theGraphOfAChildIsNotPartOfItsParentsSnapshot() {
        GraphDefinition<String, Step, Move> child = SnapshotGraphs.branchGraph(true);
        GraphDefinition<String, Step, Move> reworded = StateGraph.define(MachineKey.of(String.class, Step.class,
                Move.class)).initial(Step.A).terminal(Step.C).terminal(Step.B).statePolicy(Step.A, Spoken.MOVES_ON)
                .transition(Move.ADVANCE, Step.A, Step.B).endTransition()
                .transition(Move.SKIP, Step.A, Step.C).endTransition()
                .build();
        assertEquals(List.of(change(path("/policies/A/otherwise"), Policy.BRANCHES.name()).to(Spoken.MOVES_ON.name())),
                diff(child, reworded));
        assertEquals(GraphSnapshot.capture(SnapshotGraphs.submachineGraph(Verdict.DROP, child)).serialize(),
                GraphSnapshot.capture(SnapshotGraphs.submachineGraph(Verdict.DROP, reworded)).serialize());
    }

    // --- the line format ----------------------------------------------------------------------------

    @Test
    void theWholeSerializedFormIsTheVersionedLineContract() {
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.minimalGraph());
        assertEquals(MINIMAL, snapshot.serialize());
        assertEquals(snapshot.fieldTexts(), GraphSnapshot.parse(MINIMAL).fieldTexts());
    }

    @Test
    void everyEscapedCharacterSurvivesTheRoundTrip() {
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.variant()
                .hookName(new HookName("back\\slash\ttab\nline\rreturn ñ 世界")).build());
        assertTrue(snapshot.serialize().contains(
                        "/transitions/NEW/PREPARE/afterCommit\tback\\\\slash\\ttab\\nline\\rreturn ñ 世界\n"),
                snapshot.serialize());
        assertEquals(snapshot.fieldTexts(), GraphSnapshot.parse(snapshot.serialize()).fieldTexts());
        assertEquals("back\\slash\ttab\nline\rreturn ñ 世界",
                GraphSnapshot.parse(snapshot.serialize()).fieldTexts()
                        .get(new SnapshotPath("/transitions/NEW/PREPARE/afterCommit")));
    }

    @Test
    void theFieldsAreSortedWhateverOrderTheyArrivedIn() {
        GraphSnapshot snapshot = GraphSnapshot.parse(HEADER + "/states/1\tCLOSED\n/initial\tOPEN\n");
        assertEquals(List.of(new SnapshotPath("/initial"), new SnapshotPath("/states/1")),
                List.copyOf(snapshot.fieldTexts().keySet()));
        assertEquals(HEADER + "/initial\tOPEN\n/states/1\tCLOSED\n", snapshot.serialize());
    }

    /** The order of a path is the order of its text, so an index of two digits stands between those of one. */
    @Test
    void thePathsSortAsTheirTexts() {
        List<String> texts = List.of(
                "/states/10", "/states/2", "/states/1", "/states", "", "/Z", "/a b", "/states/count");
        List<SnapshotPath> paths = texts.stream().map(SnapshotPath::new).sorted().toList();
        assertEquals(texts.stream().sorted().toList(), paths.stream().map(SnapshotPath::value).toList());
        assertEquals(texts.stream().sorted().toList(), paths.stream().map(SnapshotPath::toString).toList());
        assertEquals(ArgumentError.NULL_VALUE.message(),
                assertThrows(NullPointerException.class, () -> new SnapshotPath(null)).getMessage());
    }

    @Test
    void theFieldsCannotBeChangedThroughTheSnapshot() {
        Map<SnapshotPath, String> fields = GraphSnapshot.capture(SnapshotGraphs.minimalGraph()).fieldTexts();
        assertThrows(UnsupportedOperationException.class,
                () -> fields.put(new SnapshotPath("/initial"), Flow.CLOSED.name()));
    }

    // --- what parse rejects -------------------------------------------------------------------------

    @Test
    void anUnknownVersionIsRejected() {
        assertMessage("graphmaquina-snapshot-v2\n/initial\tOPEN\n", Reported.UNSUPPORTED_VERSION);
        assertMessage("graphmaquina-snapshot-v3\n/initial\tOPEN\n", Reported.UNSUPPORTED_VERSION);
        assertMessage("", Reported.UNSUPPORTED_VERSION);
    }

    @Test
    void aVersionLineWithAStrayCarriageReturnNamesTheCarriageReturn() {
        assertMessage("graphmaquina-snapshot-v1\r\n/initial\tOPEN\r\n",
                Reported.UNSUPPORTED_VERSION + " \"graphmaquina-snapshot-v1\\r\", "
                        + "expected \"graphmaquina-snapshot-v1\"");
    }

    @Test
    void aMissingFinalLineFeedIsRejected() {
        assertMessage(HEADER + "/initial\tOPEN", "must end with a line feed");
    }

    @Test
    void aLineWithoutASeparatorIsRejected() {
        assertMessage(HEADER + "/initial OPEN\n", "line 2 has no separator");
        assertMessage(HEADER + "/initial\tOPEN\n\n", "line 3 has no separator");
    }

    @Test
    void anExtraUnescapedSeparatorIsRejected() {
        assertMessage(HEADER + "/initial\tOPEN\tCLOSED\n", "line 2 has more than one unescaped separator");
    }

    @Test
    void anUnknownEscapeIsRejected() {
        assertMessage(HEADER + "/initial\t\\x\n", "line 2 carries the unknown escape <\\x>");
    }

    @Test
    void aTruncatedEscapeIsRejected() {
        assertMessage(HEADER + "/initial\tOPEN\\\n", "line 2 ends with a truncated escape");
    }

    @Test
    void aRepeatedPathIsRejected() {
        assertMessage(HEADER + "/initial\tOPEN\n/initial\tCLOSED\n",
                "the path </initial> is repeated on line 3");
    }

    @Test
    void aNullArgumentIsAProgrammingError() {
        assertThrows(NullPointerException.class, () -> GraphSnapshot.capture(null));
        assertThrows(NullPointerException.class, () -> GraphSnapshot.parse(null));
    }

    @Test
    void aSnapshotOfEveryFixtureRoundTrips() {
        for (GraphSnapshot snapshot : List.of(
                GraphSnapshot.capture(SnapshotGraphs.variant().build()),
                GraphSnapshot.capture(SnapshotGraphs.cycleGraph(Step.B)),
                GraphSnapshot.capture(TestDomain.graph(Duration.ofSeconds(30))),
                GraphSnapshot.capture(SnapshotGraphs.publication().build()),
                GraphSnapshot.capture(SnapshotGraphs.publication().republished(true).build()),
                GraphSnapshot.capture(SnapshotGraphs.submachineGraph(Verdict.DROP)))) {
            assertEquals(snapshot.fieldTexts(), GraphSnapshot.parse(snapshot.serialize()).fieldTexts());
            assertEquals(snapshot.serialize(), GraphSnapshot.parse(snapshot.serialize()).serialize());
        }
    }

    private static void assertMessage(String text, String expected) {
        IllegalArgumentException error =
                assertThrows(IllegalArgumentException.class, () -> GraphSnapshot.parse(text));
        assertTrue(error.getMessage().contains(expected), error.getMessage());
    }

    /** How a snapshot writes how many elements a list has. */
    private static String count(int elements) {
        return String.valueOf(elements);
    }

    private static Map<SnapshotPath, String> under(GraphSnapshot snapshot, String prefix) {
        Map<SnapshotPath, String> selected = new LinkedHashMap<>();
        for (Map.Entry<SnapshotPath, String> entry : snapshot.fieldTexts().entrySet()) {
            if (entry.getKey().value().startsWith(prefix)) {
                selected.put(entry.getKey(), entry.getValue());
            }
        }
        return selected;
    }

    /** The publication machine whose first rule is {@code first} and whose second is the example's. */
    private static GraphDefinition<String, TicketState, TicketChange> firstRule(RecoveryRule<TicketChange> first) {
        return SnapshotGraphs.publication().rules(List.of(first, SnapshotGraphs.REJECTED_RULE)).build();
    }

    /** Reasons whose name, text and {@code toString()} all differ, so a snapshot shows which of them it records. */
    @Getter
    @RequiredArgsConstructor
    private enum Spoken implements RejectionReason {

        PREPARE_FIRST("nothing is prepared yet"),
        MOVES_ON("a moves on");

        private final String text;

        @Override
        public String toString() { return "spoken: " + text; }
    }
}
