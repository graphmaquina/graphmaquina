package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * The name of a class, its packages separated by dots, as a command line gives it to {@code java} or to javac. A build
 * may write anything there, so this holds no promise that the name is one Java accepts.
 *
 * @param value the qualified name
 */
record ClassName(@NonNull String value) {

    /** The class file of a top-level class of this name. */
    ResourceName classFile() {
        return new ResourceName(value.replace('.', '/') + FileKind.CLASS);
    }

    @Override
    public String toString() {
        return value;
    }
}
