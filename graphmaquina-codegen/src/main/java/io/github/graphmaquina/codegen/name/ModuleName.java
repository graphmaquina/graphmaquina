package io.github.graphmaquina.codegen.name;

import lombok.NonNull;

/** The name of a module of the Java platform or of the application, such as {@code java.base}. */
public record ModuleName(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
