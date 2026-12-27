package io.github.graphmaquina.codegen.manifest;

import lombok.RequiredArgsConstructor;

/** Why a document may not hold a path of an inventory, printed as the refusal of that path words it. */
@RequiredArgsConstructor
enum InventoryProblem {

    NO_PATH("is not a path"),
    NOT_RELATIVE("must be relative"),
    ESCAPES_ROOT("escapes its root"),
    NO_FILE("names no file"),
    NO_JAVA_SOURCE("names no Java source");

    private final String description;

    @Override
    public String toString() {
        return description;
    }
}
