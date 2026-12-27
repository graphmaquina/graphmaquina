package io.github.graphmaquina.test.snapshot;

import io.github.graphmaquina.test.internal.Argument;
import io.github.graphmaquina.test.internal.Checks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/**
 * The difference between two snapshots, path by path, in canonical path order. A path missing from one
 * side is a change against the value on the other, and it stays distinguishable from a path present with
 * an empty value: both halves of a {@link Change} are optional.
 */
@Getter
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class GraphDiff {

    private final List<Change> changes;

    public static GraphDiff compare(GraphSnapshot expected, GraphSnapshot actual) {
        Map<SnapshotPath, String> left = Argument.EXPECTED.require(expected).fieldTexts();
        Map<SnapshotPath, String> right = Argument.ACTUAL.require(actual).fieldTexts();
        Set<SnapshotPath> paths = new TreeSet<>(left.keySet());
        paths.addAll(right.keySet());
        List<Change> changes = new ArrayList<>();
        for (SnapshotPath path : paths) {
            Optional<String> before = Optional.ofNullable(left.get(path));
            Optional<String> after = Optional.ofNullable(right.get(path));
            if (!before.equals(after)) {
                changes.add(new Change(path, before, after));
            }
        }
        return new GraphDiff(List.copyOf(changes));
    }

    public boolean isEmpty() {
        return changes.isEmpty();
    }

    /**
     * One line per change, each terminated by a line feed, with the escapes of the snapshot format. A
     * present value is quoted — so an empty one reads as {@code ""} — and an absent one reads as
     * {@code <absent>}. A quote inside a value is escaped as {@code \"} as well, since the quotes are what
     * delimit it; the snapshot format itself does not escape it. An empty difference renders as the empty
     * string.
     */
    public String render() {
        StringBuilder text = new StringBuilder();
        for (Change change : changes) {
            text.append(SnapshotCodec.escape(change.path().value()))
                    .append(": ")
                    .append(Checks.describeMismatch(render(change.expectedText()), render(change.actualText())))
                    .append('\n');
        }
        return text.toString();
    }

    private static String render(Optional<String> valueText) {
        return valueText.map((String presentText) ->
                "\"" + SnapshotCodec.escape(presentText).replace("\"", "\\\"") + "\"").orElse("<absent>");
    }

    /**
     * One differing path with the value each snapshot carries for it, empty where the path is absent.
     *
     * @param path the field path that differs
     * @param expectedText the value of the first snapshot, empty when it does not carry the path
     * @param actualText the value of the second snapshot, empty when it does not carry the path
     */
    public record Change(@NonNull SnapshotPath path, @NonNull Optional<String> expectedText,
            @NonNull Optional<String> actualText) {

        public Change {
        }
    }
}
