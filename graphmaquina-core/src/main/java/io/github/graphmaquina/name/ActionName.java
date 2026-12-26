package io.github.graphmaquina.name;

import io.github.graphmaquina.internal.Messages;
import lombok.NonNull;

/** The name of an action, as drawings, records, logs and messages report it. */
public record ActionName(@NonNull String value) implements CallbackName {

    /** Refuses a blank text. */
    public ActionName {
        if (value.isBlank()) {
            throw new IllegalArgumentException(Messages.BLANK_NAME_MESSAGE);
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
