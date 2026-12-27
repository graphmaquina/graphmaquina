package io.github.graphmaquina.test.snapshot;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The line format of a snapshot: a version line, then one {@code path TAB value} line per field, each
 * terminated by a line feed. Backslash, tab, line feed and carriage return are escaped in both halves, so
 * the separator and the line break are never ambiguous and a value may be empty or carry any text at all.
 *
 * <p>Only {@code graphmaquina-snapshot-v1} is read; a document with any other version line is refused.
 */
final class SnapshotCodec {

    private static final String VERSION_LINE = "graphmaquina-snapshot-v1";

    private SnapshotCodec() { }

    /** Writes the fields in the iteration order of the map, which {@link GraphSnapshot} keeps canonical. */
    static String renderDocument(Map<SnapshotPath, String> fieldTexts) {
        StringBuilder text = new StringBuilder(VERSION_LINE).append('\n');
        for (Map.Entry<SnapshotPath, String> field : fieldTexts.entrySet()) {
            text.append(escape(field.getKey().value())).append('\t').append(escape(field.getValue())).append('\n');
        }
        return text.toString();
    }

    static Map<SnapshotPath, String> parseFieldTexts(String text) {
        String[] lines = text.split("\n", -1);
        if (!VERSION_LINE.equals(lines[0])) {
            throw new IllegalArgumentException("unsupported snapshot version \"" + escape(lines[0])
                    + "\", expected \"" + VERSION_LINE + "\"");
        }
        if (!lines[lines.length - 1].isEmpty()) {
            throw new IllegalArgumentException("the snapshot must end with a line feed");
        }
        Map<SnapshotPath, String> fieldTexts = new LinkedHashMap<>();
        for (int number = 1; number < lines.length - 1; number++) {
            decodeLine(fieldTexts, lines[number], number + 1);
        }
        return fieldTexts;
    }

    static String escape(String text) {
        return text.replace("\\", "\\\\").replace("\t", "\\t")
                .replace("\n", "\\n").replace("\r", "\\r");
    }

    private static void decodeLine(Map<SnapshotPath, String> fieldTexts, String line, int number) {
        StringBuilder current = new StringBuilder();
        SnapshotPath path = null;
        boolean escaped = false;
        for (int index = 0; index < line.length(); index++) {
            char character = line.charAt(index);
            if (escaped) {
                current.append(unescape(character, number));
                escaped = false;
            } else if (character == '\\') {
                escaped = true;
            } else if (character == '\t') {
                if (path != null) {
                    throw new IllegalArgumentException(describeLine(number)
                            + " has more than one unescaped separator");
                }
                path = new SnapshotPath(current.toString());
                current.setLength(0);
            } else {
                current.append(character);
            }
        }
        if (escaped) {
            throw new IllegalArgumentException(describeLine(number) + " ends with a truncated escape");
        }
        if (path == null) {
            throw new IllegalArgumentException(describeLine(number) + " has no separator");
        }
        if (fieldTexts.put(path, current.toString()) != null) {
            throw new IllegalArgumentException("the path <" + path + "> is repeated on " + describeLine(number));
        }
    }

    /** A line of the document, the first being 1, as a refusal names it. */
    private static String describeLine(int number) {
        return "line " + number;
    }

    private static char unescape(char character, int number) {
        return switch (character) {
            case '\\' -> '\\';
            case 't' -> '\t';
            case 'n' -> '\n';
            case 'r' -> '\r';
            default -> throw new IllegalArgumentException(describeLine(number)
                    + " carries the unknown escape <\\" + character + ">");
        };
    }
}
