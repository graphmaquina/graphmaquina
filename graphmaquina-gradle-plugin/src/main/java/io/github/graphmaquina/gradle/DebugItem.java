package io.github.graphmaquina.gradle;

import lombok.RequiredArgsConstructor;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/** The kinds of debugging information that a {@code -g:} option of javac names. */
@RequiredArgsConstructor
enum DebugItem {

    /** The {@code LineNumberTable} attribute. */
    LINES("lines"),

    /** The {@code LocalVariableTable} attribute. */
    VARS("vars"),

    /** The {@code SourceFile} attribute. */
    SOURCE("source");

    /** What a {@code -g:} option starts with, ahead of the items it names. */
    static final String OPTION_PREFIX = "-g:";

    /** What stands after {@link #OPTION_PREFIX} in the option that names no item at all. */
    private static final String NONE_SPELLING = "none";

    private final String spelling;

    /**
     * The items {@code spelling}, the text after {@code -g:} in an option, asks for: none for {@code none}, else the
     * words of a list, split at every run of commas; empty when a word is no item, on which javac rejects the option.
     */
    static Optional<Set<DebugItem>> namedBy(String spelling) {
        if (spelling.equals(NONE_SPELLING)) {
            return Optional.of(Set.of());
        }
        Set<DebugItem> items = EnumSet.noneOf(DebugItem.class);
        for (String word : spelling.split(",+")) {
            Optional<DebugItem> named = Arrays.stream(values())
                    .filter((DebugItem item) -> item.spelling.equals(word)).findFirst();
            if (named.isEmpty()) {
                return Optional.empty();
            }
            items.add(named.get());
        }
        return Optional.of(items);
    }
}
