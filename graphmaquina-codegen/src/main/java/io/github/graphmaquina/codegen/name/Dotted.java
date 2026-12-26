package io.github.graphmaquina.codegen.name;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** What every name made of segments does with its dots. */
final class Dotted {

    private Dotted() {
    }

    /** The segments of {@code text}, as many as its dots and one more, empty ones included. */
    static List<SimpleName> segments(String text) {
        return Arrays.stream(text.split("\\.", -1)).map(SimpleName::new).toList();
    }

    static String joinedText(List<SimpleName> segments) {
        return segments.stream().map(SimpleName::value).collect(Collectors.joining("."));
    }

    /** What follows the last dot of {@code text}, all of it when it has none. */
    static String simpleText(String text) {
        return text.substring(text.lastIndexOf('.') + 1);
    }

    /** What precedes the last dot of {@code text}, empty when it has none. */
    static String qualifierText(String text) {
        return text.substring(0, Math.max(text.lastIndexOf('.'), 0));
    }
}
