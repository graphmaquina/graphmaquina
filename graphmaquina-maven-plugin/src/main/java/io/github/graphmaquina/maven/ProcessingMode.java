package io.github.graphmaquina.maven;

import java.util.Optional;
import java.util.stream.Stream;

/** What javac does with the annotation processors, as {@code -proc:} and {@code <proc>} tell it. */
enum ProcessingMode {

    /** Compiles without running any. */
    NONE,

    /** Runs them and compiles nothing. */
    ONLY,

    /** Runs them and compiles. */
    FULL;

    /**
     * The mode {@code setting} names, in capitals or not, so that a mode is refused before anything is retired however
     * the build spells it.
     *
     * @param setting the value of the option
     * @return the mode; empty for a value that names none, which is left to javac
     */
    static Optional<ProcessingMode> of(SettingValue setting) {
        return Stream.of(values())
            .filter((ProcessingMode mode) -> mode.toString().equalsIgnoreCase(setting.value()))
            .findFirst();
    }

    /** The mode as javac spells it. */
    @Override
    public String toString() {
        return Spelling.kebabCase(this).toString();
    }
}
