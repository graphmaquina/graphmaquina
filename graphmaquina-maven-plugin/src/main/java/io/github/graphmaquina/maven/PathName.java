package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * One name of a path: that of a file, or of one directory above it. Two names are the same only when they are spelled
 * the same, capitals included, on every platform, as the scanner of the compiler and the generator compare them.
 *
 * @param value the name
 */
record PathName(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
