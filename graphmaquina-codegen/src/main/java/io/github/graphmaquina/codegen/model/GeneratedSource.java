package io.github.graphmaquina.codegen.model;

import io.github.graphmaquina.codegen.name.TypeName;
import lombok.NonNull;

/** One emitted compilation unit, ready to be written under the package path of the top-level type it declares. */
public record GeneratedSource(@NonNull TypeName qualifiedName, @NonNull String content) {

    public GeneratedSource {
    }
}
