package io.github.graphmaquina.test.snapshot;

import lombok.NonNull;

/**
 * Where a field stands in a snapshot, such as {@code /transitions/NEW/PREPARE/to}. It is a type so that a path cannot
 * be read for the value a {@link GraphDiff.Change} gives beside it. It sorts as its text, by {@link String#compareTo},
 * which is the order a snapshot is written in. A snapshot read back may carry any text as a path, so only a null one is
 * refused.
 */
public record SnapshotPath(@NonNull String value) implements Comparable<SnapshotPath> {

    /** The path of that segment alone. */
    static SnapshotPath root(Segment segment) {
        return new SnapshotPath("/" + segment);
    }

    /** The path of a fixed segment under this one. */
    SnapshotPath child(Segment segment) {
        return new SnapshotPath(value + "/" + segment);
    }

    /** The path of a state or an identifier under this one, by its name. */
    SnapshotPath named(Enum<?> constant) {
        return new SnapshotPath(value + "/" + constant.name());
    }

    /** The path of the element at {@code index} under this one. */
    SnapshotPath at(int index) {
        return new SnapshotPath(value + "/" + index);
    }

    @Override
    public int compareTo(SnapshotPath other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
