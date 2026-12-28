package consumer;

import static consumer.GraphAssertionErrors.assertFailure;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.RejectionReason;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.test.GraphAssert;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.TransitionAssert;
import io.github.graphmaquina.test.fixtures.TestDomain;
import io.github.graphmaquina.test.fixtures.TestDomain.Entity;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import io.github.graphmaquina.test.snapshot.GraphSnapshot;
import io.github.graphmaquina.test.snapshot.SnapshotPath;
import java.util.Map;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * {@code isGate()} and {@code isExternal()} read the edge's marks off its spec: each passes on an edge of its kind and
 * fails, naming the edge, the mark and both values, on any other. A snapshot records each mark only where the graph
 * declares it, so a graph without gates or external edges captures what it always did.
 */
class TransitionAssertEdgeKindTest {

    private static final Context GRAPH = Context.TEST_DOMAIN;

    private static GraphDefinition<Entity, State, Id> graph() {
        return StateGraph.define(TestDomain.KEY).initial(State.NEW).terminal(State.DONE).terminal(State.FAILED)
                .statePolicy(State.NEW, Refusal.A_NEW_ONE_IS_PREPARED)
                .statePolicy(State.READY, Refusal.A_READY_ONE_FINISHES)
                .transition(Id.PREPARE, State.NEW, State.READY).endTransition()
                .transition(Id.RECOVER, State.READY, State.READY).gate().endTransition()
                .transition(Id.FINISH, State.READY, State.DONE).endTransition()
                .transition(Id.ABANDON, State.READY, State.FAILED).external().endTransition()
                .build();
    }

    @Test
    void aGateMatchesIsGateAndRefusesIsExternal() {
        TransitionAssert<Entity, State, Id> gate = GraphAssert.assertThat(graph()).transition(State.READY, Id.RECOVER);

        assertSame(gate, gate.isGate());
        assertFailure(assertThrows(GraphAssertionError.class, gate::isExternal),
                GRAPH.state(State.READY).edge(Id.RECOVER),
                Property.EXTERNAL, Boolean.TRUE, Boolean.FALSE);
    }

    @Test
    void anExternalEdgeMatchesIsExternalAndRefusesIsGate() {
        TransitionAssert<Entity, State, Id> external =
                GraphAssert.assertThat(graph()).transition(State.READY, Id.ABANDON);

        assertSame(external, external.isExternal());
        assertFailure(assertThrows(GraphAssertionError.class, external::isGate),
                GRAPH.state(State.READY).edge(Id.ABANDON),
                Property.GATE, Boolean.TRUE, Boolean.FALSE);
    }

    @Test
    void anOrdinaryEdgeIsNeither() {
        TransitionAssert<Entity, State, Id> edge = GraphAssert.assertThat(graph()).transition(State.NEW, Id.PREPARE);

        assertFailure(assertThrows(GraphAssertionError.class, edge::isGate), GRAPH.state(State.NEW).edge(Id.PREPARE),
                Property.GATE, Boolean.TRUE, Boolean.FALSE);
        assertFailure(assertThrows(GraphAssertionError.class, edge::isExternal),
                GRAPH.state(State.NEW).edge(Id.PREPARE),
                Property.EXTERNAL, Boolean.TRUE, Boolean.FALSE);
    }

    @Test
    void aSnapshotRecordsTheMarksOnlyWhereTheGraphDeclaresThem() {
        Map<SnapshotPath, String> fields = GraphSnapshot.capture(graph()).fieldTexts();

        assertEquals(SnapshotChanges.TRUE, fields.get(new SnapshotPath("/transitions/READY/RECOVER/gate")));
        assertEquals(SnapshotChanges.TRUE, fields.get(new SnapshotPath("/transitions/READY/ABANDON/external")));
        assertFalse(fields.containsKey(new SnapshotPath("/transitions/READY/RECOVER/external")));
        assertFalse(fields.containsKey(new SnapshotPath("/transitions/READY/ABANDON/gate")));
        assertFalse(fields.containsKey(new SnapshotPath("/transitions/NEW/PREPARE/gate")));
        assertFalse(fields.containsKey(new SnapshotPath("/transitions/NEW/PREPARE/external")));
    }

    /** What {@code NEW} and {@code READY} say to an identifier they have no edge for. */
    @Getter
    @RequiredArgsConstructor
    private enum Refusal implements RejectionReason {

        A_NEW_ONE_IS_PREPARED("a new entity is prepared"),
        A_READY_ONE_FINISHES("a ready entity finishes");

        private final String text;
    }
}
