package io.github.graphmaquina.fixtures;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** The digest by which the characterization tests pin many observations with one text. */
public final class Digests {

    private Digests() { }

    /** A new SHA-256 digest, which every Java platform has. */
    public static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException absent) {
            throw new IllegalStateException(absent);
        }
    }
}
