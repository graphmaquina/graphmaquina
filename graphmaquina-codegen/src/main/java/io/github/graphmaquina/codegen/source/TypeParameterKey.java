package io.github.graphmaquina.codegen.source;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import java.util.List;
import lombok.NonNull;

/**
 * Identity of one declared type parameter: the declaration that owns it and its zero-based position in that
 * declaration's parameter list. Two parameters spelled {@code T} by different declarations never share a key,
 * so a substitution environment can never replace one with the other.
 */
public record TypeParameterKey(@NonNull Owner owner, int position) {

    public TypeParameterKey {
        if (position < 0) {
            throw new IllegalArgumentException("position must not be negative: " + position);
        }
    }

    /**
     * The declaration that owns a type parameter. One of a method never equals one of a type, so method parameters
     * never enter a class substitution environment.
     */
    public sealed interface Owner {
    }

    /** The class, interface, enum, record or annotation {@code type}. */
    public record OfType(@NonNull TypeName type) implements Owner {

        public OfType {
        }
    }

    /**
     * One method of {@code declaringType}, told apart from its overloads by its parameter types, each as it was read
     * from the declaration, with type variables rendered by their own simple names: {@code map(T)} of {@code fx.Base}
     * for a method {@code <T extends Number> T map(T value)}.
     */
    public record OfMethod(@NonNull TypeName declaringType, @NonNull MemberName method,
            @NonNull List<RenderedType> parameterTypes) implements Owner {

        public OfMethod {
            parameterTypes = List.copyOf(parameterTypes);
        }
    }
}
