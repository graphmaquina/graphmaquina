package io.github.graphmaquina.codegen.source;

import io.github.graphmaquina.codegen.name.TypeName;
import lombok.NonNull;

/**
 * What tells one declaration from every other in a recursion guard. One canonical name can name two types, one of a
 * named package and one of the unnamed package, so a guard keys a type by its side of that name too, and the two never
 * share a guard.
 *
 * @param unnamed whether the unnamed package declares the type
 * @param type the canonical name of the type
 */
record DeclarationKey(boolean unnamed, @NonNull TypeName type) {
}
