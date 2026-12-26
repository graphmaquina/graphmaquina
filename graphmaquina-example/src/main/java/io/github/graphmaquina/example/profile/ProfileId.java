package io.github.graphmaquina.example.profile;

import lombok.NonNull;

/** Identifies a {@link Profile}; it prints as the text it holds. */
public record ProfileId(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
