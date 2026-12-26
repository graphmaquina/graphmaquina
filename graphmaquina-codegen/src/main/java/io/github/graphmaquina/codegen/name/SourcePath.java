package io.github.graphmaquina.codegen.name;

import java.nio.file.Path;
import lombok.NonNull;

/**
 * How diagnostics and the published index name an original source: by its path relative to the project directory, or by
 * its absolute path for a file on another root, always with forward slashes. It is no {@link Path}, whose text depends
 * on the platform, and no {@link RelativePath}, since it may be absolute.
 */
public record SourcePath(@NonNull String value) {

    /** {@code path} as it is, relative or absolute, with forward slashes. */
    public static SourcePath of(@NonNull Path path) {
        return new SourcePath(ForwardSlashes.textOf(path));
    }

    @Override
    public String toString() {
        return value;
    }
}
