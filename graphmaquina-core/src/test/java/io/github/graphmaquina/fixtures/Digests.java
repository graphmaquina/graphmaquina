package io.github.graphmaquina.fixtures;

import java.security.MessageDigest;
import lombok.SneakyThrows;

/** The digest by which the characterization tests pin many observations with one text. */
public final class Digests {

    private Digests() { }

    /** A new SHA-256 digest, which every Java platform has. */
    @SneakyThrows
    public static MessageDigest sha256() {
        return MessageDigest.getInstance("SHA-256");
    }
}
