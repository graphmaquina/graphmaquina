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

    static SnapshotPath path(String pathText) {
        return new SnapshotPath(pathText);
    }

    /** The start of a change of the value at {@code path}, which was {@code expectedText}. */
    static From change(SnapshotPath path, String expectedText) {
        return new From(path, expectedText);
    }

    static GraphDiff.Change removed(SnapshotPath path, String expectedText) {
        return new GraphDiff.Change(path, Optional.of(expectedText), Optional.empty());
    }

    static GraphDiff.Change added(SnapshotPath path, String actualText) {
        return new GraphDiff.Change(path, Optional.empty(), Optional.of(actualText));
    }

    static List<GraphDiff.Change> diff(GraphDefinition<?, ?, ?> before, GraphDefinition<?, ?, ?> after) {
        return GraphDiff.compare(GraphSnapshot.capture(before), GraphSnapshot.capture(after)).changes();
    }

    static <E, S extends Enum<S>, T extends Enum<T>> String render(GraphDefinition<E, S, T> definition) {
        return GraphvizExporter.render(GraphView.of(definition));
    }

    /** A change that still lacks its new value, so that the old and the new one cannot be swapped in one call. */
    record From(SnapshotPath path, String expectedText) {

        GraphDiff.Change to(String actualText) {
            return new GraphDiff.Change(path, Optional.of(expectedText), Optional.of(actualText));
        }
    }
}
