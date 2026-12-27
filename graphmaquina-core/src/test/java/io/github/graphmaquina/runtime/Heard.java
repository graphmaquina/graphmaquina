package io.github.graphmaquina.runtime;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** A callback of an observer that a test heard. */
@Getter
@RequiredArgsConstructor
enum Heard {

    STARTED("onStarted"), COMPLETED("onCompleted"), FAILED("onFailed");

    /** The name of the callback, as the library writes it in a warning. */
    private final String callback;

    /** The warning that the library logs, after its level, when an {@code observer} throws {@code thrown} here. */
    String warning(Class<?> observer, Throwable thrown) {
        return "WARNING: the observer " + observer.getName() + " threw in " + callback + " for Doc/DocStatus SUBMIT | "
                + thrown;
    }
}
