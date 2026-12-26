package io.github.graphmaquina.codegen.model;

import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import java.util.List;
import lombok.NonNull;

/** One candidate original member (method or field) a generated symbol may resolve to. */
public record MemberDescriptor(@NonNull TypeName declaringType, @NonNull MemberName name,
        @NonNull List<RenderedType> parameterTypes, @NonNull RenderedType returnType, @NonNull SymbolKind role,
        boolean staticMember, @NonNull SourceLocation origin) {

    public MemberDescriptor {
        parameterTypes = List.copyOf(parameterTypes);
    }
}
