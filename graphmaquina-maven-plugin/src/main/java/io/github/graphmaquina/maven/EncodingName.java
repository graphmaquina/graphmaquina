package io.github.graphmaquina.maven;

import lombok.NonNull;

import java.nio.charset.Charset;
import java.util.Optional;

/**
 * The name of an encoding, as the build spells it. It is no {@link Charset}: the JVM running Maven may not know a name
 * that the javac of the compilation, or the generator, reads, and the request carries the name as it is written.
 *
 * @param value the name, such as {@code UTF-8}
 */
record EncodingName(@NonNull String value) {

    /** The charset this JVM knows by this name or by an alias of it; empty when it knows none. */
    Optional<Charset> charset() {
        try {
            return Charset.isSupported(value) ? Optional.of(Charset.forName(value)) : Optional.empty();
        } catch (IllegalArgumentException illegal) {
            return Optional.empty();
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
