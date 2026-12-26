package io.github.graphmaquina.codegen.source;

import io.github.graphmaquina.codegen.name.SimpleName;
import lombok.NonNull;

/**
 * One lookup of a simple name that {@link DeclarationIndex} is in the middle of, so that the walk of a hierarchy that
 * leads back to it ends there.
 *
 * @param place where the name is looked up
 * @param declaration the declaration it is looked up from
 * @param name the name looked up
 */
record NameLookup(@NonNull Place place, @NonNull DeclarationKey declaration, @NonNull SimpleName name) {

    /** Where a simple name is looked up. */
    enum Place {
        /** In the scope of the header of the declaration, where its own member types are not visible. */
        HEADER,
        /** In the scope of the body of the declaration. */
        BODY,
        /** Among the member types the declaration declares or inherits. */
        MEMBERS
    }
}
