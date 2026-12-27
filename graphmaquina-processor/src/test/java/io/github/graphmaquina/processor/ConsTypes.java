package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;

/** The names of the set of the package {@code cons}, a consumer of machines that a jar holds, and of its companion. */
final class ConsTypes {

    static final TypeName SHELF = new TypeName("cons.Shelf");
    static final TypeName SHELF_RUNTIME = new TypeName("cons.ShelfRuntime");

    private ConsTypes() { }
}
