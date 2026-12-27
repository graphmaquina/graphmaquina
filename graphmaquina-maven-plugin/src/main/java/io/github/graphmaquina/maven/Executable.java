package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * A {@code java} or {@code javac} as the build configures it: a path, or a bare name the {@code PATH} is searched for,
 * which {@link Jdk} finds as the process start finds it. It keeps the spelling of the build, which refusals quote and
 * the process start is given.
 *
 * @param value the path or the bare name
 */
record Executable(@NonNull String value) {

    /** This executable as Windows names its file, with the extension {@code .exe}. */
    Executable onWindows() {
        return new Executable(value + ".exe");
    }

    @Override
    public String toString() {
        return value;
    }
}
