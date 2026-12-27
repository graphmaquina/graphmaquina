package consumer;

import static consumer.SnapshotChanges.HEADER;
import static consumer.SnapshotChanges.TRUE;
import static io.github.graphmaquina.test.fixtures.Policy.FINISH_ONLY;
import static io.github.graphmaquina.test.fixtures.Policy.PREPARE_FIRST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.dsl.StateGraph;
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
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

    /** A definition whose {@code automaticFrom} fails the test, so a capture that calls it cannot go unnoticed. */
    @SuppressWarnings("unchecked")
    private static GraphDefinition<Entity, State, Id> refusingAutomaticFrom(GraphDefinition<Entity, State, Id> real) {
        return (GraphDefinition<Entity, State, Id>) Proxy.newProxyInstance(
                AutomaticSnapshotTest.class.getClassLoader(), new Class<?>[] {GraphDefinition.class},
                (Object proxy, Method method, Object[] args) -> {
                    if (method.getName().equals("automaticFrom")) {
                        throw new AssertionError("automaticFrom was called");
                    }
                    return method.invoke(real, args);
                });
    }

    @Test
    void aGraphWithoutTwoAutomaticEdgesInAStateNeverAsksForTheirOrder() {
        GraphDefinition<Entity, State, Id> none = TestDomain.graph(Duration.ofSeconds(1));
        assertEquals(GraphSnapshot.capture(none).serialize(),
                GraphSnapshot.capture(refusingAutomaticFrom(none)).serialize());
        GraphDefinition<Entity, State, Id> single = StateGraph.define(TestDomain.KEY).initial(State.NEW)
                .terminal(State.DONE).terminal(State.FAILED)
                .statePolicy(State.NEW, PREPARE_FIRST.text()).statePolicy(State.READY, FINISH_ONLY.text())
                .transition(Id.PREPARE, State.NEW, State.READY).automatic().endTransition()
                .transition(Id.RECOVER, State.NEW, State.FAILED).endTransition()
                .transition(Id.FINISH, State.READY, State.DONE).automatic().endTransition()
                .build();
        GraphSnapshot snapshot = GraphSnapshot.capture(refusingAutomaticFrom(single));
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
