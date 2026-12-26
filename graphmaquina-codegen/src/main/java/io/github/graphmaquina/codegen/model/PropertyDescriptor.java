package io.github.graphmaquina.codegen.model;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.TypeName;
import lombok.NonNull;

/**
 * The property a {@code @GraphProperty} member exports: its logical name and the marked declaration it was read
 * from, a field or a getter, with the type that declares it. No accessor is resolved here: the annotation processor
 * looks for the readers and writers later.
 */
public record PropertyDescriptor(@NonNull TypeName declaringType, @NonNull MemberName logicalName,
        @NonNull MemberName declarationName, boolean directGetter, @NonNull SourceLocation origin) {

    public PropertyDescriptor {
    }
}
