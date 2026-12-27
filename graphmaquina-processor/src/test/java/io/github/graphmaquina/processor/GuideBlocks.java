package io.github.graphmaquina.processor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * The fenced code blocks of a guide under {@code docs/}, whose directory the build names in the system property
 * {@value #DOCS}. A fence is a line that starts with three backticks once its indentation is left out, so a block
 * indented in a list item is read too; a fence left open runs to the end of the guide.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class GuideBlocks {
    private static final String FENCE = "```";

    /**
     * One fenced block: its language; the line of its opening fence, counted from 1; and its code, the lines between
     * the two fences, joined by newlines.
     */
    record Block(Language language, int line, String code) { }

    /** The first word of the info string of a block's opening fence, empty for a bare fence. */
    record Language(String value) { }

    /** The text of the guide {@code page}, such as {@code coordination.md}. */
    static String read(Path page) throws IOException {
        return Files.readString(BuildDirectory.DOCS.path().resolve(page), StandardCharsets.UTF_8);
    }

    /** Every fenced block of {@code text}, in order. */
    static List<Block> of(String text) {
        List<String> lines = List.of(text.split("\n", -1));
        List<Block> blocks = new ArrayList<>();
        int index = 0;
        while (index < lines.size()) {
            String line = lines.get(index).stripLeading();
            if (line.startsWith(FENCE)) {
                int close = closing(lines, index + 1);
                blocks.add(new Block(language(line), index + 1, String.join("\n", lines.subList(index + 1, close))));
                index = close + 1;
            } else {
                index++;
            }
        }
        return blocks;
    }

    /** The index of the first fence from {@code from} on, or the number of lines when there is none. */
    private static int closing(List<String> lines, int from) {
        for (int index = from; index < lines.size(); index++) {
            if (lines.get(index).stripLeading().startsWith(FENCE)) {
                return index;
            }
        }
        return lines.size();
    }

    /** The first word of the info string of {@code fence}. */
    private static Language language(String fence) {
        return new Language(fence.substring(FENCE.length()).strip().split("\\s+", 2)[0]);
    }
}
