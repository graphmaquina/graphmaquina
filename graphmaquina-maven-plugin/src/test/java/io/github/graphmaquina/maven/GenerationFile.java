package io.github.graphmaquina.maven;

import java.nio.file.Path;
import lombok.RequiredArgsConstructor;

/** The files the goals of one compilation leave in its work directory, by the names the generator gives them. */
@RequiredArgsConstructor
enum GenerationFile {

    ANNOTATION_MANIFEST("annotation-manifest.json"),
    REQUEST("request.json"),
    SEALED_INVENTORY("owned-outputs.json"),
    PENDING_INVENTORY("owned-outputs.pending.json");

    private final String spelling;

    /** This file of the compilation of {@code sourceSet}, relative to the project directory. */
    Path in(SourceSet sourceSet) {
        return Path.of("target/graphmaquina", sourceSet.toString(), spelling);
    }
}
