package io.github.graphmaquina.gradle;

import lombok.RequiredArgsConstructor;

/**
 * The files of a source set's work directory that the plugin names. {@link #toString()} answers the location of a file
 * relative to that directory.
 */
@RequiredArgsConstructor
enum WorkFile {

    /** The request every step of one source set's cycle reads. */
    REQUEST("request.json"),

    /** The request of the export task. */
    EXPORT_REQUEST("export-request.json"),

    /** The request of the listing task. */
    LIST_EXPORTS_REQUEST("list-exports-request.json"),

    /**
     * The manifest the generator writes for the compilation that follows it. The name is a copy:
     * {@code GenerationFiles.MANIFEST}, in {@code graphmaquina-codegen}, owns it.
     */
    ANNOTATION_MANIFEST("annotation-manifest.json"),

    /**
     * The inventory the completion seals once javac succeeded, registered as an output of the compilation. The name is
     * a copy: {@code GenerationFiles.INVENTORY}, in {@code graphmaquina-codegen}, owns it.
     */
    SEALED_INVENTORY("owned-outputs.json");

    private final String spelling;

    @Override
    public String toString() {
        return spelling;
    }
}
