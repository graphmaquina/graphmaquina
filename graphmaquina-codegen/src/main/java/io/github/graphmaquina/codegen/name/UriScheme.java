package io.github.graphmaquina.codegen.name;

import java.net.URI;
import lombok.NonNull;

/** The schemes of the URIs javac gives the files it reads, whose names no letter case tells apart. */
public enum UriScheme {

    /** A file of the default file system. */
    FILE,
    /** An entry of an archive. */
    JAR;

    /** Whether {@code uri} is of this scheme. */
    public boolean isOf(@NonNull URI uri) {
        return name().equalsIgnoreCase(uri.getScheme());
    }
}
