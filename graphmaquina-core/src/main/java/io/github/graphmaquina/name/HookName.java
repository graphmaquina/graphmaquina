package io.github.graphmaquina.name;

import io.github.graphmaquina.internal.Messages;
import lombok.NonNull;

/** The name of a post-commit hook, as drawings, logs and messages report it. */
public record HookName(@NonNull String value) implements CallbackName {

    /** Refuses a blank text. */
    public HookName {
        if (value.isBlank()) {
            throw new IllegalArgumentException(Messages.BLANK_NAME_MESSAGE);
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
