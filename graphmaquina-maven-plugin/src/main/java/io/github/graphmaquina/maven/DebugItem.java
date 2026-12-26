package io.github.graphmaquina.maven;

import lombok.RequiredArgsConstructor;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** The debugging information a {@code -g:} option of javac lists. */
@RequiredArgsConstructor
enum DebugItem {

    LINES("lines"),
    VARS("vars"),

    /** The {@code SourceFile} attribute, which names the source a class file was compiled from. */
    SOURCE("source");

    /** The value that asks for no debugging information, which javac reads as a list of no item. */
    private static final SettingValue NO_ITEM = new SettingValue("none");

    private final String spelling;

    /**
     * The items one {@code -g:} option lists, as javac reads it: none for {@code -g:none}, else the names between its
     * commas, each of which must be an item exactly as javac spells it.
     *
     * @param list the value of the option
     * @return the items, none among them; empty when javac cannot read the option, which is left to it
     */
    static Optional<Set<DebugItem>> listedIn(SettingValue list) {
        Set<DebugItem> items = EnumSet.noneOf(DebugItem.class);
        if (list.equals(NO_ITEM)) {
            return Optional.of(items);
        }
        for (String name : list.value().split(",+")) {
            Optional<DebugItem> item = Stream.of(values())
                .filter((DebugItem candidate) -> candidate.spelling.equals(name)).findFirst();
            if (item.isEmpty()) {
                return Optional.empty();
            }
            items.add(item.get());
        }
        return Optional.of(items);
    }
}
