package io.github.graphmaquina.gradle;

import lombok.RequiredArgsConstructor;

import java.util.Optional;

/**
 * The options of javac the plugin reads or gives whose value follows the option in the same argument.
 * {@link #toString()} answers what such an argument starts with, its value following at once.
 */
@RequiredArgsConstructor
enum JoinedJavacOption {

    /** Whether to run annotation processors and to write classes: a {@link ProcessingMode}. */
    PROCESSING("-proc:"),

    /** The debugging information javac writes: a {@link DebugList}. */
    DEBUG("-g:"),

    /**
     * The manifest the StateGraph annotation processor reads. The name between the {@code -A} and the {@code =} of
     * javac is a copy: {@code ProcessorOption}, in {@code graphmaquina-processor}, owns it.
     */
    MANIFEST("-Agraphmaquina.annotationManifest=");

    private final String prefix;

    /** The value {@code argument} gives this option; empty when it is not this option. */
    Optional<String> valueText(String argument) {
        return argument.startsWith(prefix) ? Optional.of(argument.substring(prefix.length())) : Optional.empty();
    }

    @Override
    public String toString() {
        return prefix;
    }
}
