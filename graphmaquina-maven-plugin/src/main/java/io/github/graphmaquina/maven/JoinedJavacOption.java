package io.github.graphmaquina.maven;

import lombok.RequiredArgsConstructor;

import java.util.Optional;

/**
 * The javac options this plugin reads whose value follows the option in the same argument, after a colon or an
 * {@code =}. An argument that only starts like one of them, such as {@code -g}, is another option.
 */
@RequiredArgsConstructor
enum JoinedJavacOption {

    /** Whether to run annotation processing, and to compile: a {@link ProcessingMode}. javac takes the last one. */
    PROCESSING("-proc:"),

    /**
     * The debugging information javac writes, a list of {@link DebugItem}s. javac takes every one of these options, not
     * the last: it writes an item when any of them lists it.
     */
    DEBUG("-g:"),

    /**
     * The manifest that describes this compilation to the annotation processor. The name between the {@code -A} and the
     * {@code =} of javac is a copy. Owner: {@code ProcessorOption} of the annotation processor.
     */
    MANIFEST("-Agraphmaquina.annotationManifest=");

    private final String prefix;

    /** The value {@code argument} gives this option; empty when it is not this option. */
    Optional<SettingValue> valueIn(JavacArgument argument) {
        return argument.value().startsWith(prefix)
            ? Optional.of(new SettingValue(argument.value().substring(prefix.length())))
            : Optional.empty();
    }

    /** What an argument that gives this option starts with, its value following at once. */
    @Override
    public String toString() {
        return prefix;
    }
}
