package io.github.graphmaquina.maven;

import lombok.RequiredArgsConstructor;

import java.util.Optional;
import java.util.stream.Stream;

/** What javac does with the annotation processors, as {@code -proc:} and {@code <proc>} tell it. */
@RequiredArgsConstructor
enum ProcessingMode {

    /** Compiles without running any. */
    NONE("none"),

    /** Runs them and compiles nothing. */
    ONLY("only"),

    /** Runs them and compiles. */
    FULL("full");

    private final String spelling;

    /**
     * The mode {@code setting} names, in capitals or not, so that a mode is refused before anything is retired however
     * the build spells it.
     *
     * @param setting the value of the option
     * @return the mode; empty for a value that names none, which is left to javac
     */
    static Optional<ProcessingMode> of(SettingValue setting) {
        return Stream.of(values())
            .filter((ProcessingMode mode) -> mode.spelling.equalsIgnoreCase(setting.value()))
            .findFirst();
    }
}
