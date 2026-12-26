package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * The phase an execution is bound to. A POM may name any, {@code none} and phases of no lifecycle included, so this is
 * no closed set; the constants are the default phases of the goals in {@link PluginGoal}.
 *
 * @param value the phase, as Maven or a POM spells it
 */
record Phase(@NonNull String value) {

    static final Phase PROCESS_SOURCES = new Phase("process-sources");
    static final Phase COMPILE = new Phase("compile");
    static final Phase PROCESS_TEST_SOURCES = new Phase("process-test-sources");
    static final Phase TEST_COMPILE = new Phase("test-compile");

    @Override
    public String toString() {
        return value;
    }
}
