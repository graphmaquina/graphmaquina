package io.github.graphmaquina.codegen.fixture;

import io.github.graphmaquina.codegen.name.RelativePath;
import java.nio.file.Path;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * The files the generator keeps in its work directory and in the class output. Other tools find them by these names,
 * so they are written out here and never taken from the generator: a test that looks for one fails if it is renamed.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public enum OutputFile {

    ANNOTATION_MANIFEST("annotation-manifest.json"),
    /** Where the generator first writes the manifest of a compilation that has not completed, for itself alone. */
    UNFINISHED_ANNOTATION_MANIFEST("annotation-manifest.pending.json.tmp"),
    PROCESSOR_INVENTORY("processor-inventory.json"),
    OWNED_OUTPUTS("owned-outputs.json"),
    PENDING_OWNED_OUTPUTS("owned-outputs.pending.json"),
    /** The export index, below the root of the class output or of the jar that publishes it. */
    PUBLISHED_INDEX("META-INF/graphmaquina/exports.json"),
    /** The export index of a compilation that has not completed, below the same root. */
    PENDING_INDEX("META-INF/graphmaquina/pending-exports.json");

    private final String text;

    /** This file below {@code root}, which may not exist yet. */
    public Path in(Path root) {
        return root.resolve(text);
    }

    /** The path of this file below its root, as an inventory lists it. */
    public RelativePath path() {
        return new RelativePath(text);
    }

    /** The same path, as a message spells it. */
    @Override
    public String toString() {
        return text;
    }
}
