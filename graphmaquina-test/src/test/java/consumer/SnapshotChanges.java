package consumer;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.export.GraphView;
import io.github.graphmaquina.export.GraphvizExporter;
import io.github.graphmaquina.test.snapshot.GraphDiff;
import io.github.graphmaquina.test.snapshot.GraphSnapshot;
import io.github.graphmaquina.test.snapshot.SnapshotPath;
import java.util.List;
import java.util.Optional;

/**
 * The changes the snapshot tests expect of a diff, and the two ways they read a graph: as the changes between two
 * snapshots and as a diagram. A path is a {@link SnapshotPath} and a value is a text, so one cannot stand for the other.
 */
final class SnapshotChanges {

    /** The first line of every serialized snapshot: the format and its version. */
    static final String HEADER = "graphmaquina-snapshot-v1\n";

    /** How a snapshot writes a flag that is set. */
    static final String TRUE = "true";

    /** How a snapshot writes a flag that is not set. */
    static final String FALSE = "false";

    private SnapshotChanges() { }

    static SnapshotPath path(String text) {
        return new SnapshotPath(text);
    }

    static GraphDiff.Change change(SnapshotPath path, String expected, String actual) {
        return new GraphDiff.Change(path, Optional.of(expected), Optional.of(actual));
    }

    static GraphDiff.Change removed(SnapshotPath path, String expected) {
        return new GraphDiff.Change(path, Optional.of(expected), Optional.empty());
    }

    static GraphDiff.Change added(SnapshotPath path, String actual) {
        return new GraphDiff.Change(path, Optional.empty(), Optional.of(actual));
    }

    static List<GraphDiff.Change> diff(GraphDefinition<?, ?, ?> before, GraphDefinition<?, ?, ?> after) {
        return GraphDiff.compare(GraphSnapshot.capture(before), GraphSnapshot.capture(after)).changes();
    }

    static <E, S extends Enum<S>, T extends Enum<T>> String render(GraphDefinition<E, S, T> definition) {
        return GraphvizExporter.render(GraphView.of(definition));
    }
}
