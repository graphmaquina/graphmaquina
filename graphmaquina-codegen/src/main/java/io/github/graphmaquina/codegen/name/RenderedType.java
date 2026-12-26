package io.github.graphmaquina.codegen.name;

import java.util.List;
import java.util.stream.Collectors;
import lombok.NonNull;

/**
 * A use of a type, written out: a canonical name with its type arguments and array dimensions, a type variable, a
 * primitive type or {@code void}, such as {@code java.util.Map<K, pay.Order>[]}. It is no name, so a type is never
 * looked up by it; the generator and the processor compare the ones they render, so both build them here.
 */
public record RenderedType(@NonNull String value) {

    /** The wildcard without a bound. */
    public static final RenderedType WILDCARD = new RenderedType("?");

    /** {@code type} without type arguments, a primitive type or an array type included. */
    public static RenderedType of(@NonNull Class<?> type) {
        return new RenderedType(type.getCanonicalName());
    }

    /** {@code type} without type arguments. */
    public static RenderedType of(@NonNull TypeName type) {
        return new RenderedType(type.value());
    }

    /** This type, a class or an interface, with {@code arguments}, at least one, as its type arguments. */
    public RenderedType withArguments(@NonNull List<RenderedType> arguments) {
        return new RenderedType(value + arguments.stream().map(RenderedType::value)
                .collect(Collectors.joining(", ", "<", ">")));
    }

    /** The member type {@code member} of this type, whose own type arguments stay written. */
    public RenderedType member(@NonNull SimpleName member) {
        return new RenderedType(value + '.' + member);
    }

    /** The wildcard whose upper bound is this type. */
    public RenderedType asUpperBound() {
        return new RenderedType(WILDCARD + " extends " + value);
    }

    /** The wildcard whose lower bound is this type. */
    public RenderedType asLowerBound() {
        return new RenderedType(WILDCARD + " super " + value);
    }

    /** An array of this type. */
    public RenderedType array() {
        return new RenderedType(value + "[]");
    }

    @Override
    public String toString() {
        return value;
    }
}
