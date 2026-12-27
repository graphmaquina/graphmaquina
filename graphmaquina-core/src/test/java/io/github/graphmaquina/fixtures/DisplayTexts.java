package io.github.graphmaquina.fixtures;

import java.util.Locale;

/** What the constants of a test print of themselves instead of their names, as an application's may. */
public final class DisplayTexts {

    private DisplayTexts() { }

    /** The display text of {@code state}. */
    public static String stage(Enum<?> state) {
        return "stage " + state.name().toLowerCase(Locale.ROOT);
    }

    /** The display text of {@code id}, an identifier of a transition. */
    public static String move(Enum<?> id) {
        return "move " + id.name().toLowerCase(Locale.ROOT);
    }
}
