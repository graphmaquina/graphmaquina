package io.github.graphmaquina.gradle;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The properties of {@code GenerateGraphApi} that it only names, since javac or the generator owns what they locate,
 * each with the location a build script tries to give it.
 */
@Getter
@RequiredArgsConstructor
enum DerivedLocation {

    ANNOTATION_MANIFEST("annotationManifest", "layout.buildDirectory.file(\"custom/annotation-manifest.json\")"),
    CLASSES_OUTPUT("classesOutput", "layout.buildDirectory.dir(\"custom/classesOutput\")"),
    PROCESSOR_SOURCES_OUTPUT("processorSourcesOutput",
            "layout.buildDirectory.dir(\"custom/processorSourcesOutput\")");

    private final String property;

    /** The Kotlin DSL of the location. */
    private final String locationSource;
}
