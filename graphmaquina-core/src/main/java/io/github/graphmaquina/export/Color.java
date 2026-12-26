package io.github.graphmaquina.export;

import java.util.regex.Pattern;
import lombok.NonNull;

/**
 * A color of a {@link GraphvizTheme}: a hex {@code #RRGGBB} or {@code #RRGGBBAA} value, in either case; an alpha of
 * {@code 00} is transparent. Two colors are equal when their texts are, so {@code #FFFFFF} and {@code #ffffff} differ.
 *
 * @param value the color as Graphviz reads it
 */
public record Color(@NonNull String value) {

    private static final Pattern HEX = Pattern.compile("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?");

    /**
     * Refuses a text of any other form.
     *
     * @throws IllegalArgumentException quoting {@code value} if it is not {@code #RRGGBB} or {@code #RRGGBBAA}
     */
    public Color {
        if (!HEX.matcher(value).matches()) {
            throw new IllegalArgumentException("a color must be #RRGGBB or #RRGGBBAA: \"" + value + "\"");
        }
    }

    /** The text of the color alone. */
    @Override
    public String toString() {
        return value;
    }
}
