package io.github.graphmaquina.gradle;

import lombok.NonNull;

/**
 * The binary name of a class that the plugin names without loading it, since the generator and the annotation
 * processor never reach its classpath.
 */
record ClassName(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
