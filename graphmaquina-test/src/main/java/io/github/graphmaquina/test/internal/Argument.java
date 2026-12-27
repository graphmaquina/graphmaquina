package io.github.graphmaquina.test.internal;

import java.util.Objects;

/** The arguments this module checks for null by hand, each refused by a message that is its name and nothing else. */
public enum Argument {
    ACTUAL,
    ASSERTIONS,
    DEFINITION,
    DELEGATE,
    DIFF,
    EXPECTED,
    LOADER,
    OPTIONS,
    REPORTER,
    RESOURCE,
    SOURCE_ROOT,
    TEXT;

    private final String label = LabelStyle.LOWER_CAMEL.label(this);

    /**
     * {@code value}, which was passed as this argument.
     *
     * @throws NullPointerException if it is null
     */
    public <T> T require(T value) {
        return Objects.requireNonNull(value, label);
    }
}
