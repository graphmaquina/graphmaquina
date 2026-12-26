package io.github.graphmaquina.codegen.name;

import lombok.NonNull;

/** The identifier of a local variable, a parameter or a field of a generated source. */
public record VariableName(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
