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
import static io.github.graphmaquina.test.fixtures.CallbackNames.AUDIT_HOOK;
import static io.github.graphmaquina.test.fixtures.CallbackNames.CLOSE_ACTION;
import static io.github.graphmaquina.test.fixtures.CallbackNames.FIRST_GUARD;
import static io.github.graphmaquina.test.fixtures.CallbackNames.NOTIFY_HOOK;
import static io.github.graphmaquina.test.fixtures.CallbackNames.PREPARE_ACTION;
import static io.github.graphmaquina.test.fixtures.CallbackNames.READY_CONDITION;
import static io.github.graphmaquina.test.fixtures.CallbackNames.SECOND_GUARD;
import static io.github.graphmaquina.test.fixtures.CallbackNames.STALLED_CONDITION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.TransitionKind;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.test.fixtures.Policy;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.Flow;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.Gate;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.Id;
import io.github.graphmaquina.test.fixtures.SnapshotGraphs.Step;
import io.github.graphmaquina.test.fixtures.TestDomain;
import io.github.graphmaquina.test.snapshot.GraphDiff;
import io.github.graphmaquina.test.snapshot.GraphSnapshot;
import io.github.graphmaquina.test.snapshot.SnapshotPath;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Contract of the structural diff. Each property {@link SnapshotGraphs} can vary is changed on its own in a
 * pair of graphs built with the real DSL, and the diff must name exactly the paths that changed — including
 * the ones no diagram shows, such as a timeout, an exception class or a hook, and including the identifier
 * of an edge. A path present on one side only stays distinguishable from a path present with an empty
 * value.
 */
class GraphDiffTest {

    private static final String EDGE = "/transitions/NEW/PREPARE";
    private static final ActionName START_ACTION = new ActionName("start");
    private static final Duration SHORT = Duration.ofSeconds(1);
    private static final Duration LONG = Duration.ofSeconds(30);

    // --- the premise of this task: differences the visual projection cannot show --------------------

    @Test
    void snapshotDiffIdentifiesTimeoutProperty() {
        GraphSnapshot before = GraphSnapshot.capture(TestDomain.graph(SHORT));
        GraphSnapshot after = GraphSnapshot.capture(TestDomain.graph(LONG));
        GraphDiff diff = GraphDiff.compare(before, after);
        assertEquals(List.of(new GraphDiff.Change(path(EDGE + "/timeout"),
                Optional.of(SHORT.toString()), Optional.of(LONG.toString()))), diff.changes());
        assertEquals(before.fieldTexts(), GraphSnapshot.parse(before.serialize()).fieldTexts());
    }

    /**
     * A timeout, an exception class, a hook and the mode of a guard on an edge that is asynchronous anyway
     * leave the diagram untouched, so the rendering of the two graphs is identical character for character
     * while the snapshot still names the path that differs.
     */
    @Test
    void aGuardATimeoutAHookAndAFailureClassDifferWhileTheDiagramIsIdentical() {
        assertInvisibleToTheDiagram(SnapshotGraphs.variant().build(),
                SnapshotGraphs.variant().timeout(LONG).build(),
                List.of(change(path(EDGE + "/timeout"), SHORT.toString()).to(LONG.toString())));
        assertInvisibleToTheDiagram(SnapshotGraphs.variant().build(),
                SnapshotGraphs.variant().hookName(NOTIFY_HOOK).build(),
                List.of(change(path(EDGE + "/afterCommit"), AUDIT_HOOK.value()).to(NOTIFY_HOOK.value())));
        assertInvisibleToTheDiagram(SnapshotGraphs.variant().build(),
                SnapshotGraphs.variant().failsOn(IllegalStateException.class).build(),
                List.of(change(path(EDGE + "/failsOn/0"),
                        IOException.class.getName()).to(IllegalStateException.class.getName())));
        assertInvisibleToTheDiagram(SnapshotGraphs.variant().build(),
                SnapshotGraphs.variant().asyncSecondGuard(true).build(),
                List.of(change(path(EDGE + "/guards/1/async"), FALSE).to(TRUE)));
    }

    /**
     * Two graphs with the same states, the same endpoints and the same action, differing only in the
     * identifier of their single edge. The identifier is part of every edge path, so the snapshot shows it.
     */
    @Test
    void aChangedIdentifierIsADifferenceEvenWithTheSameEndpointsAndAction() {
        GraphDiff diff = GraphDiff.compare(
                GraphSnapshot.capture(SnapshotGraphs.identityGraph(Gate.CLOSE)),
                GraphSnapshot.capture(SnapshotGraphs.identityGraph(Gate.REOPEN)));
        assertFalse(diff.isEmpty(), "a changed identifier must be a difference");
        assertEquals(List.of(
                        removed(path("/transitions/OPEN/CLOSE/action/async"), FALSE),
                        removed(path("/transitions/OPEN/CLOSE/action/name"), CLOSE_ACTION.value()),
                        removed(path("/transitions/OPEN/CLOSE/failsOn/count"), "0"),
                        removed(path("/transitions/OPEN/CLOSE/guards/count"), "0"),
                        removed(path("/transitions/OPEN/CLOSE/kind"), TransitionKind.ACTION.name()),
                        removed(path("/transitions/OPEN/CLOSE/to"), Flow.CLOSED.name()),
                        added(path("/transitions/OPEN/REOPEN/action/async"), FALSE),
                        added(path("/transitions/OPEN/REOPEN/action/name"), CLOSE_ACTION.value()),
                        added(path("/transitions/OPEN/REOPEN/failsOn/count"), "0"),
                        added(path("/transitions/OPEN/REOPEN/guards/count"), "0"),
                        added(path("/transitions/OPEN/REOPEN/kind"), TransitionKind.ACTION.name()),
                        added(path("/transitions/OPEN/REOPEN/to"), Flow.CLOSED.name())),
                diff.changes());
    }

    // --- one property at a time ---------------------------------------------------------------------

    @Test
    void theNameOfAnActionIsOneChange() {
        assertEquals(List.of(change(path(EDGE + "/action/name"), PREPARE_ACTION.value()).to(START_ACTION.value())),
                diff(SnapshotGraphs.variant().build(),
                        SnapshotGraphs.variant().actionName(START_ACTION).build()));
    }

    @Test
    void theModeOfAGuardIsOneChange() {
        assertEquals(List.of(change(path(EDGE + "/guards/1/async"), FALSE).to(TRUE)),
                diff(SnapshotGraphs.variant().build(),
                        SnapshotGraphs.variant().asyncSecondGuard(true).build()));
    }

    @Test
    void theOrderOfTheGuardsIsVisible() {
        assertEquals(List.of(change(path(EDGE + "/guards/0/name"), FIRST_GUARD.value()).to(SECOND_GUARD.value()),
                        change(path(EDGE + "/guards/1/name"), SECOND_GUARD.value()).to(FIRST_GUARD.value())),
                diff(SnapshotGraphs.variant().build(),
                        SnapshotGraphs.variant().reversedGuards(true).build()));
    }

    @Test
    void theRecoveryIdentifierIsOneChange() {
        assertEquals(List.of(change(path(EDGE + "/onFailure"), Id.RECOVER.name()).to(Id.FINISH.name())),
                diff(SnapshotGraphs.variant().build(),
                        SnapshotGraphs.variant().onFailure(Id.FINISH).build()));
    }

    @Test
    void theExceptionClassThatTriggersTheRouteIsOneChange() {
        assertEquals(List.of(change(path(EDGE + "/failsOn/0"),
                        IOException.class.getName()).to(IllegalStateException.class.getName())),
                diff(SnapshotGraphs.variant().build(),
                        SnapshotGraphs.variant().failsOn(IllegalStateException.class).build()));
    }

    @Test
    void theAfterCommitHookIsOneChange() {
        assertEquals(List.of(change(path(EDGE + "/afterCommit"), AUDIT_HOOK.value()).to(NOTIFY_HOOK.value())),
                diff(SnapshotGraphs.variant().build(),
                        SnapshotGraphs.variant().hookName(NOTIFY_HOOK).build()));
    }

    @Test
    void theDefaultReasonOfAStateIsOneChange() {
        assertEquals(List.of(change(path("/policies/READY/otherwise"),
                        Policy.ONLY_PREPARE.name()).to(Policy.NO_RETURN.name())),
                diff(SnapshotGraphs.variant().build(),
                        SnapshotGraphs.variant().policyReason(Policy.NO_RETURN).build()));
    }

    @Test
    void theReasonDeclaredForOneIdentifierIsOneChange() {
        assertEquals(List.of(change(path("/policies/READY/rejects/PREPARE"),
                        Policy.PREPARE_BELONGS_TO_NEW.name()).to(Policy.ALREADY_PREPARED.name())),
                diff(SnapshotGraphs.variant().build(),
                        SnapshotGraphs.variant().rejectReason(Policy.ALREADY_PREPARED).build()));
    }

    @Test
    void aPeerWithTheSameSimpleNameIsStillADifferentPeer() {
        assertEquals(List.of(change(path("/watches/READY/peer/entity"), java.util.Date.class.getName())
                .to(java.sql.Date.class.getName())),
                diff(SnapshotGraphs.variant().build(),
                        SnapshotGraphs.variant().sqlPeer(true).build()));
    }

    @Test
    void theOrderOfTheWatchRulesIsVisible() {
        assertEquals(List.of(
                        change(path("/watches/READY/rules/0/condition"), READY_CONDITION.value())
                                .to(STALLED_CONDITION.value()),
                        change(path("/watches/READY/rules/0/transition"), Id.FINISH.name()).to(Id.ABANDON.name()),
                        change(path("/watches/READY/rules/1/condition"), STALLED_CONDITION.value())
                                .to(READY_CONDITION.value()),
                        change(path("/watches/READY/rules/1/transition"), Id.ABANDON.name()).to(Id.FINISH.name())),
                diff(SnapshotGraphs.variant().build(),
                        SnapshotGraphs.variant().reversedRules(true).build()));
    }

    @Test
    void removingAWatchRemovesEveryFieldOfIt() {
        assertEquals(List.of(
                        removed(path("/watches/READY/peer/entity"), java.util.Date.class.getName()),
                        removed(path("/watches/READY/peer/states"),
                                TestDomain.State.class.getName()),
                        removed(path("/watches/READY/peer/transitions"),
                                TestDomain.Id.class.getName()),
                        removed(path("/watches/READY/rules/0/condition"), READY_CONDITION.value()),
                        removed(path("/watches/READY/rules/0/transition"), Id.FINISH.name()),
                        removed(path("/watches/READY/rules/1/condition"), STALLED_CONDITION.value()),
                        removed(path("/watches/READY/rules/1/transition"), Id.ABANDON.name()),
                        removed(path("/watches/READY/rules/count"), "2")),
                diff(SnapshotGraphs.variant().build(),
                        SnapshotGraphs.variant().watched(false).build()));
    }

    @Test
    void theInitialStateIsOneChange() {
        assertEquals(List.of(change(path("/initial"), Step.A.name()).to(Step.B.name())),
                diff(SnapshotGraphs.cycleGraph(Step.A), SnapshotGraphs.cycleGraph(Step.B)));
    }

    @Test
    void terminalityChangesWithTheExitItRemoves() {
        assertEquals(List.of(
                        change(path("/policies/B/otherwise"),
                                "terminal state B accepts no transitions").to(Policy.NO_WAY_BACK.name()),
                        removed(path("/terminals/B"), TRUE),
                        added(path("/transitions/B/SKIP/failsOn/count"), "0"),
                        added(path("/transitions/B/SKIP/guards/count"), "0"),
                        added(path("/transitions/B/SKIP/kind"), TransitionKind.MOVE.name()),
                        added(path("/transitions/B/SKIP/to"), Step.C.name())),
                diff(SnapshotGraphs.branchGraph(true), SnapshotGraphs.branchGraph(false)));
    }

    // --- the shape of the diff itself ---------------------------------------------------------------

    @Test
    void twoIdenticalGraphsDifferInNothing() {
        GraphDiff diff = GraphDiff.compare(GraphSnapshot.capture(SnapshotGraphs.variant().build()),
                GraphSnapshot.capture(SnapshotGraphs.variant().build()));
        assertTrue(diff.isEmpty());
        assertEquals(List.of(), diff.changes());
        assertEquals("", diff.render());
    }

    @Test
    void anAbsentFieldIsNotAnEmptyOne() {
        GraphDiff diff = GraphDiff.compare(
                GraphSnapshot.parse(HEADER + "/a\t\n/b\tkept\n"),
                GraphSnapshot.parse(HEADER + "/b\tkept\n"));
        assertFalse(diff.isEmpty());
        assertEquals(List.of(new GraphDiff.Change(new SnapshotPath("/a"), Optional.of(""), Optional.empty())),
                diff.changes());
        assertEquals("/a: expected \"\" but was <absent>\n", diff.render());
    }

    @Test
    void renderNamesEveryChangeWithItsEscapedValues() {
        GraphDiff diff = GraphDiff.compare(
                GraphSnapshot.parse(HEADER + "/one\tplain\n"),
                GraphSnapshot.parse(HEADER + "/one\ttwo\\tlines\\nhere\n/two\t\n"));
        assertEquals("/one: expected \"plain\" but was \"two\\tlines\\nhere\"\n"
                + "/two: expected <absent> but was \"\"\n", diff.render());
    }

    /**
     * Quotes delimit a value, so a quote inside one is escaped: without that, a value that contains the
     * words {@code " but was "} makes two different changes render as the very same line.
     */
    @Test
    void renderEscapesTheQuotesOfAValueSoDifferentChangesNeverReadTheSame() {
        GraphDiff first = GraphDiff.compare(
                GraphSnapshot.parse(HEADER + "/p\ta\" but was \"b\n"),
                GraphSnapshot.parse(HEADER + "/p\tc\n"));
        GraphDiff second = GraphDiff.compare(
                GraphSnapshot.parse(HEADER + "/p\ta\n"),
                GraphSnapshot.parse(HEADER + "/p\tb\" but was \"c\n"));
        assertEquals("/p: expected \"a\\\" but was \\\"b\" but was \"c\"\n", first.render());
        assertEquals("/p: expected \"a\" but was \"b\\\" but was \\\"c\"\n", second.render());
        assertNotEquals(first.render(), second.render());
    }

    /** A backslash is doubled and a quote gets one in front, so {@code x\"y} and {@code x"y} stay apart. */
    @Test
    void renderKeepsABackslashBeforeAQuoteApartFromTheQuoteAlone() {
        GraphDiff diff = GraphDiff.compare(
                GraphSnapshot.parse(HEADER + "/p\tx\\\\\"y\n"),
                GraphSnapshot.parse(HEADER + "/p\tx\"y\n"));
        assertEquals("/p: expected \"x\\\\\\\"y\" but was \"x\\\"y\"\n", diff.render());
    }

    @Test
    void theChangesAreReadOnly() {
        GraphDiff diff = GraphDiff.compare(GraphSnapshot.capture(SnapshotGraphs.branchGraph(true)),
                GraphSnapshot.capture(SnapshotGraphs.branchGraph(false)));
        List<GraphDiff.Change> changes = diff.changes();
        assertThrows(UnsupportedOperationException.class, changes::clear);
    }

    @Test
    void aNullArgumentIsAProgrammingError() {
        GraphSnapshot snapshot = GraphSnapshot.capture(SnapshotGraphs.minimalGraph());
        assertThrows(NullPointerException.class, () -> GraphDiff.compare(null, snapshot));
        assertThrows(NullPointerException.class, () -> GraphDiff.compare(snapshot, null));
        SnapshotPath changed = new SnapshotPath("/a");
        Optional<String> before = Optional.of("a");
        Optional<String> after = Optional.of("b");
        assertThrows(NullPointerException.class, () -> new GraphDiff.Change(null, before, after));
        assertThrows(NullPointerException.class, () -> new GraphDiff.Change(changed, null, after));
        assertThrows(NullPointerException.class, () -> new GraphDiff.Change(changed, before, null));
    }

    private static void assertInvisibleToTheDiagram(GraphDefinition<?, ?, ?> before,
            GraphDefinition<?, ?, ?> after, List<GraphDiff.Change> expected) {
        assertEquals(render(before), render(after), "this change must not be visible in the diagram");
        assertEquals(expected, diff(before, after));
    }
}
