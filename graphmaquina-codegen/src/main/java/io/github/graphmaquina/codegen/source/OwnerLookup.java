package io.github.graphmaquina.codegen.source;

import lombok.NonNull;

/**
 * One implicit owner of an inner type that {@link DeclarationIndex} is in the middle of computing, so that a hierarchy
 * javac rejects as cyclic, which leads back to it, takes the owner raw there.
 *
 * @param header whether the header of {@code context} uses the type, rather than its body
 * @param context the declaration that uses the type
 * @param member the inner type whose owner is computed
 */
record OwnerLookup(boolean header, @NonNull DeclarationKey context, @NonNull DeclarationKey member) {
}
