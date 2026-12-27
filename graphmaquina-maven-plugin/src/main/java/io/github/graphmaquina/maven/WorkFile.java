package io.github.graphmaquina.maven;

import lombok.RequiredArgsConstructor;

import java.nio.file.Path;

/** The files of the work directory of a compilation that this plugin names. */
@RequiredArgsConstructor
enum WorkFile {

    /** The request every step of one compilation reads. */
    REQUEST("request.json"),

    /** The request of the export. */
    EXPORT_REQUEST("export-request.json"),

    /** The request of the listing of export indexes, in the work directory of the main compilation. */
    LIST_EXPORTS_REQUEST("list-exports-request.json"),

    /**
     * The manifest the generator writes and the annotation processor reads. The name is a copy. Owner:
     * {@code GenerationFiles} of the generator.
     */
    ANNOTATION_MANIFEST("annotation-manifest.json"),

    /**
     * The inventory the preparation of a cycle writes before it retires the first output of the previous one. The name
     * is a copy. Owner: {@code GenerationFiles} of the generator.
     */
    PENDING_INVENTORY("owned-outputs.pending.json");

    private final String spelling;

    /** This file of {@code workDirectory}. */
    Path in(Path workDirectory) {
        return workDirectory.resolve(spelling);
    }
}
