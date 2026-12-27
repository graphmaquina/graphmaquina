package io.github.graphmaquina.gradle;

import lombok.NonNull;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/** What a {@code -g:} option of javac asks for: the text after the colon, as the build spells it. */
record DebugList(@NonNull String value) {

    /** The list that names no item at all. */
    private static final DebugList NONE = new DebugList("none");

    /**
     * The items this list asks for: none for {@code none}, else its words, split at every run of commas; empty when a
     * word is no item, on which javac rejects the option.
     */
    Optional<Set<DebugItem>> items() {
        if (equals(NONE)) {
            return Optional.of(Set.of());
        }
        Set<DebugItem> items = EnumSet.noneOf(DebugItem.class);
        for (String word : value.split(",+")) {
            Optional<DebugItem> named = Arrays.stream(DebugItem.values())
                    .filter((DebugItem item) -> item.toString().equals(word)).findFirst();
            if (named.isEmpty()) {
                return Optional.empty();
            }
            items.add(named.get());
        }
        return Optional.of(items);
    }

    @Override
    public String toString() {
        return value;
    }
}
