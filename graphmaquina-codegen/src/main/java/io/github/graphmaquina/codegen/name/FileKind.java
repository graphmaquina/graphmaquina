package io.github.graphmaquina.codegen.name;

import java.nio.file.Path;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;

/** What a file that the generator reads, writes or retires is, as the suffix of its name tells. */
@RequiredArgsConstructor
public enum FileKind {

    JAVA_SOURCE(".java", "source file"),
    CLASS_FILE(".class", "class file"),
    DOT_DIAGRAM(".dot", "diagram"),
    JSON_DOCUMENT(".json", "JSON document");

    private final String suffix;
    private final String description;

    /** Whether the name of {@code file} ends in the suffix of this kind, even when nothing stands before it. */
    public boolean endsNameOf(@NonNull Path file) {
        return file.getFileName().toString().endsWith(suffix);
    }

    /** This kind as a diagnostic names it, such as {@code class file}. */
    public String description() {
        return description;
    }

    /** The suffix a file name of this kind ends in, such as {@code .class}. */
    @Override
    public String toString() {
        return suffix;
    }
}
