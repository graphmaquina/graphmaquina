package io.github.graphmaquina.codegen.name;

import lombok.NonNull;

/**
 * The identifier of a local variable, a parameter or a field of a generated source, or of a parameter of the method of
 * the application that one implements.
 */
public record VariableName(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
