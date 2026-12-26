package io.github.graphmaquina.gradle;

import lombok.NonNull;

import java.nio.charset.Charset;

/**
 * The name a build gives the charset of its sources. It is no {@link Charset}: a build may name one this JVM does not
 * support, which is then equal only to the very same name and reaches javac and the generator as it was written.
 */
record EncodingName(@NonNull String value) {

    /**
     * The encoding the generator reads the sources of a request that names none in. It is a copy:
     * {@code GenerationRequest}, in {@code graphmaquina-codegen}, owns that default.
     */
    static final EncodingName GENERATOR_DEFAULT = new EncodingName("UTF-8");

    /** Whether this name and {@code other} both name charsets this JVM supports, and the same one. */
    boolean sameCharset(EncodingName other) {
        try {
            return Charset.forName(value).equals(Charset.forName(other.value));
        } catch (IllegalArgumentException unsupported) {
            return false;
        }
    }

    /** Whether this JVM supports a charset of this name. */
    boolean supported() {
        try {
            return Charset.isSupported(value);
        } catch (IllegalArgumentException illegal) {
            return false;
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
