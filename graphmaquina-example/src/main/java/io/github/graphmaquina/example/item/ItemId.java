package io.github.graphmaquina.example.item;

import lombok.NonNull;

/** Identifies an {@link Item}; it prints as the text it holds. */
public record ItemId(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
