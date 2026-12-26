package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * The path of a file below an entry of a class path, its names separated by {@code /} on every platform, as a jar and a
 * class loader name it. It is no {@link java.nio.file.Path}, whose separator is the one of the platform.
 *
 * @param value the path, such as {@code p/Probe.class}
 */
record ResourceName(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
