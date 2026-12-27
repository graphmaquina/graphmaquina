package io.github.graphmaquina.processor.gen;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** What calling a method of a machine's companion does to the machine, as the method's documentation says it. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
enum CallEffect {

    /** It runs an edge. */
    RUNS("."),
    /** It only asks whether an edge would run. */
    ASKS(": it writes no state, runs no action and tells no observer.");

    private final String text;

    /** Ends the sentence that says what the method does and starts the one that says what it refuses. */
    String describe() {
        return text + " It refuses a null argument with a {@code NullPointerException} that names the parameter";
    }
}
