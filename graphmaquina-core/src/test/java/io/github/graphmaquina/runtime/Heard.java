package io.github.graphmaquina.runtime;

import java.util.Locale;

/** A callback of an observer that a test heard, as the first word of the line it keeps of it. */
enum Heard {

    STARTED, COMPLETED, FAILED;

    /** The line that also says {@code detail}. */
    String with(Object detail) {
        return this + " " + detail;
    }

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
