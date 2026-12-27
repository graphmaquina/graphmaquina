package io.github.graphmaquina.processor;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** An option this processor supports, which javac takes as {@code -A<option>=<value>}; it prints as that option. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
enum ProcessorOption {

    /** The path of the manifest the generator wrote for this compilation. */
    ANNOTATION_MANIFEST("graphmaquina.annotationManifest");

    private final String spelling;

    @Override
    public String toString() {
        return spelling;
    }
}
