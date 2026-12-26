package io.github.graphmaquina.codegen.name;

import java.nio.file.Path;

/** How a path becomes text that reads the same whichever platform wrote it. */
final class ForwardSlashes {

    private ForwardSlashes() {
    }

    /** The text of {@code path} with a forward slash for each separator of its file system. */
    static String textOf(Path path) {
        return path.toString().replace(path.getFileSystem().getSeparator(), "/");
    }
}
