package consumer;

import static consumer.SnapshotChanges.HEADER;
import static consumer.SnapshotChanges.TRUE;
import static io.github.graphmaquina.test.fixtures.Policy.FINISH_ONLY;
import static io.github.graphmaquina.test.fixtures.Policy.PREPARE_FIRST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.AutomaticChain;
import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.api.StatePolicy;
import io.github.graphmaquina.api.SubmachineSpec;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.api.WatchSpec;
import io.github.graphmaquina.dsl.StateGraph;
import io.github.graphmaquina.graph.DirectedGraph;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.GraphSnapshots;
import io.github.graphmaquina.test.fixtures.AutomaticDomain;
import io.github.graphmaquina.test.fixtures.TestDomain;
import io.github.graphmaquina.test.fixtures.TestDomain.Entity;
import io.github.graphmaquina.test.fixtures.TestDomain.Id;
import io.github.graphmaquina.test.fixtures.TestDomain.State;
import io.github.graphmaquina.test.snapshot.GoldenOptions;
import io.github.graphmaquina.test.snapshot.GraphDiff;
import io.github.graphmaquina.test.snapshot.GraphSnapshot;
import io.github.graphmaquina.test.snapshot.SnapshotPath;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Contract of the marks of the automatic vocabulary in the structural snapshot: an automatic edge, a continuing
 * {@code onFailure} route and a continuing recovery rule are recorded as {@code true} only when they are set, the
 * order of a state with two or more automatic edges is recorded under {@code /automaticOrder/<state>}, and the format
 * stays {@code graphmaquina-snapshot-v1}, so a graph that declares none of them captures what it always did.
 */
class AutomaticSnapshotTest {

    private static final String RESOURCE = Golden.AUTOMATIC_SNAPSHOT.path();

    /**
     * Answers what {@code graph} does, except {@code automaticFrom}, which fails the test, so a capture that calls it
     * cannot go unnoticed.
     */
    @RequiredArgsConstructor
    private static final class RefusingAutomaticFrom implements GraphDefinition<Entity, State, Id> {

        private final GraphDefinition<Entity, State, Id> graph;

        @Override
        public List<TransitionSpec<Entity, State, Id>> automaticFrom(State state) {
            throw new AssertionError("automaticFrom was called");
        }

        @Override
        public MachineKey<Entity, State, Id> key() { return graph.key(); }

        @Override
        public State initial() { return graph.initial(); }

        @Override
        public Set<State> terminals() { return graph.terminals(); }

        @Override
        public DirectedGraph<State, Id> graph() { return graph.graph(); }

        @Override
        public List<TransitionSpec<Entity, State, Id>> transitions() { return graph.transitions(); }

        @Override
        public List<TransitionSpec<Entity, State, Id>> outgoingFrom(State state) { return graph.outgoingFrom(state); }

        @Override
        public Optional<TransitionSpec<Entity, State, Id>> findTransition(State from, Id transition) {
            return graph.findTransition(from, transition);
        }

        @Override
        public StatePolicy<State, Id> policy(State state) { return graph.policy(state); }

        @Override
        public Optional<WatchSpec<Entity, State, Id, ?, ?, ?>> watch(State state) { return graph.watch(state); }

        @Override
        public Optional<SubmachineSpec<Entity, State, Id, ?, ?, ?>> submachine(State state) {
            return graph.submachine(state);
        }

        @Override
        public boolean hasAsync() { return graph.hasAsync(); }

        @Override
        public AutomaticChain automaticChain() { return graph.automaticChain(); }
    }

    @Test
    void theMarksAndTheOrderAreRecordedWhereTheGraphDeclaresThem() {
        Map<SnapshotPath, String> fields = GraphSnapshot.capture(AutomaticDomain.graph()).fieldTexts();
        assertEquals(TRUE, fields.get(new SnapshotPath("/transitions/NEW/PREPARE/automatic")));
        assertEquals(TRUE, fields.get(new SnapshotPath("/transitions/READY/FINISH/automatic")));
        assertEquals(TRUE, fields.get(new SnapshotPath("/transitions/READY/ABANDON/automatic")));
        assertEquals(TRUE, fields.get(new SnapshotPath("/transitions/FAILED/FINISH/automatic")));
        assertEquals(TRUE, fields.get(new SnapshotPath("/transitions/NEW/PREPARE/recoveries/0/continues")));
        assertEquals(TRUE, fields.get(new SnapshotPath("/transitions/READY/FINISH/onFailureContinues")));
        assertEquals("2", fields.get(new SnapshotPath("/automaticOrder/READY/count")));
        assertEquals(Id.FINISH.name(), fields.get(new SnapshotPath("/automaticOrder/READY/0")));
        assertEquals(Id.ABANDON.name(), fields.get(new SnapshotPath("/automaticOrder/READY/1")));
    }

    @Test
    void aMarkIsAbsentWhereTheGraphDoesNotDeclareIt() {
        Map<SnapshotPath, String> fields = GraphSnapshot.capture(AutomaticDomain.graph()).fieldTexts();
        assertFalse(fields.containsKey(new SnapshotPath("/transitions/NEW/RECOVER/automatic")));
        assertFalse(fields.containsKey(new SnapshotPath("/transitions/NEW/ABANDON/automatic")));
        assertFalse(fields.containsKey(new SnapshotPath("/transitions/NEW/PREPARE/recoveries/1/continues")));
        assertFalse(fields.containsKey(new SnapshotPath("/transitions/NEW/PREPARE/onFailureContinues")));
        assertFalse(fields.containsKey(new SnapshotPath("/transitions/READY/FINISH/recoveries/count")));
    }

    @Test
    void aStateWithOneAutomaticEdgeRecordsNoOrder() {
        Map<SnapshotPath, String> fields = GraphSnapshot.capture(AutomaticDomain.graph()).fieldTexts();
        assertTrue(fields.keySet().stream()
                .noneMatch((SnapshotPath path) -> path.value().startsWith("/automaticOrder/NEW")));
        assertTrue(fields.keySet().stream()
                .noneMatch((SnapshotPath path) -> path.value().startsWith("/automaticOrder/FAILED")));
    }

    @Test
    void aGraphWithoutMarksCapturesNoPathOfTheAutomaticVocabulary() {
        Map<SnapshotPath, String> fields = GraphSnapshot.capture(TestDomain.graph(Duration.ofSeconds(1))).fieldTexts();
        assertTrue(fields.keySet().stream().noneMatch((SnapshotPath path) ->
                path.value().contains("automatic") || path.value().contains("Automatic")
                        || path.value().endsWith("continues") || path.value().endsWith("Continues")),
                fields.keySet().toString());
        assertTrue(GraphSnapshot.capture(TestDomain.graph(Duration.ofSeconds(1))).serialize()
                .startsWith(HEADER));
    }

    @Test
    void anEdgeThatTurnsAutomaticIsOneChangeAtItsOwnPath() {
        GraphDiff difference = GraphDiff.compare(GraphSnapshot.capture(AutomaticDomain.graph(false)),
                GraphSnapshot.capture(AutomaticDomain.graph(true)));
        assertEquals("/transitions/NEW/PREPARE/automatic: expected <absent> but was \"true\"\n",
                difference.render());
    }

    @Test
    void aGraphWithoutTwoAutomaticEdgesInAStateNeverAsksForTheirOrder() {
        GraphDefinition<Entity, State, Id> none = TestDomain.graph(Duration.ofSeconds(1));
        assertEquals(GraphSnapshot.capture(none).serialize(),
                GraphSnapshot.capture(new RefusingAutomaticFrom(none)).serialize());
        GraphDefinition<Entity, State, Id> single = StateGraph.define(TestDomain.KEY).initial(State.NEW)
                .terminal(State.DONE).terminal(State.FAILED)
                .statePolicy(State.NEW, PREPARE_FIRST.text()).statePolicy(State.READY, FINISH_ONLY.text())
                .transition(Id.PREPARE, State.NEW, State.READY).automatic().endTransition()
                .transition(Id.RECOVER, State.NEW, State.FAILED).endTransition()
                .transition(Id.FINISH, State.READY, State.DONE).automatic().endTransition()
                .build();
        GraphSnapshot snapshot = GraphSnapshot.capture(new RefusingAutomaticFrom(single));
        assertEquals(TRUE, snapshot.fieldTexts().get(new SnapshotPath("/transitions/NEW/PREPARE/automatic")));
        assertTrue(snapshot.fieldTexts().keySet().stream()
                .noneMatch((SnapshotPath path) -> path.value().startsWith("/automaticOrder")));
    }

    @Test
    void aSnapshotWithMarksRoundTripsThroughTheLineFormat() {
        GraphSnapshot snapshot = GraphSnapshot.capture(AutomaticDomain.graph());
        assertEquals(snapshot.fieldTexts(), GraphSnapshot.parse(snapshot.serialize()).fieldTexts());
        assertEquals(snapshot.serialize(), GraphSnapshot.parse(snapshot.serialize()).serialize());
        assertTrue(snapshot.serialize().contains("/automaticOrder/READY/0\tFINISH\n"));
        assertTrue(snapshot.serialize().contains("/transitions/NEW/PREPARE/automatic\ttrue\n"));
    }

    @Test
    void aGraphWithMarksIsWrittenThenComparedAndAChangedMarkFails(@TempDir Path root) throws Exception {
        GraphDefinition<Entity, State, Id> graph = AutomaticDomain.graph();
        List<Path> written = new ArrayList<>();
        try (URLClassLoader loader = new URLClassLoader(new URL[] {root.toUri().toURL()}, null)) {
            GraphSnapshots.assertMatches(graph, RESOURCE, GoldenOptions.updating(loader, root, written::add));
            assertEquals(List.of(root.resolve(RESOURCE)), written);
            assertEquals(GraphSnapshot.capture(graph).serialize(),
                    Files.readString(root.resolve(RESOURCE), StandardCharsets.UTF_8));
            GraphSnapshots.assertMatches(graph, RESOURCE, GoldenOptions.readOnly(loader));
            GraphAssertionError error = assertThrows(GraphAssertionError.class, () -> GraphSnapshots
                    .assertMatches(AutomaticDomain.graph(false), RESOURCE, GoldenOptions.readOnly(loader)));
            assertEquals("/transitions/NEW/PREPARE/automatic: expected \"true\" but was <absent>\n", error.actual());
        }
    }
}
