package io.github.graphmaquina.codegen.name;

import lombok.NonNull;

/** A name or a path with every letter in one case, so that two that differ only in case are equal. */
public record FoldedName(@NonNull String value) {

    /** {@code text} with every character in one case, as {@link String#equalsIgnoreCase} compares characters. */
    public static FoldedName of(@NonNull String text) {
        StringBuilder folded = new StringBuilder(text.length());
        text.codePoints().forEach((int codePoint) ->
                folded.appendCodePoint(Character.toLowerCase(Character.toUpperCase(codePoint))));
        return new FoldedName(folded.toString());
    }

    @Override
    public String toString() {
        return value;
    }
}
