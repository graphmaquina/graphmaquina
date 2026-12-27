package io.github.graphmaquina.gradle;

import lombok.NonNull;

/** The name of an entry of an archive, with {@code /} between its directories on every operating system. */
record ArchiveEntry(@NonNull String name) {

    @Override
    public String toString() {
        return name;
    }
}
