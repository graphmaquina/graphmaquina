package io.github.graphmaquina.codegen.source;

import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.TypeParameterName;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.StringJoiner;
import javax.lang.model.type.TypeKind;
import lombok.NonNull;

/**
 * One use of a type inside a declaration header: a supertype, a type argument, a parameter type, a return type or
 * the type of a field. A use is read syntactically from an original source or materialized from a classpath header,
 * so it carries no attribution beyond the names its declaration spells.
 */
public sealed interface TypeUse {

    /** The canonical rendering of this use, as it reaches the published descriptors. */
    RenderedType render();

    /**
     * A class, interface, enum, record or annotation use. {@code name} is the canonical name once the
     * declaration index has resolved it, and the name as spelled until then; {@code owner} carries the
     * parameterization of an enclosing type when the use names an inner member type.
     */
    record Declared(@NonNull SpelledName name, List<TypeUse> arguments,
            @NonNull Optional<TypeUse> owner) implements TypeUse {

        public Declared {
            arguments = List.copyOf(arguments);
        }

        /** A use of {@code name} with no arguments and no parameterized owner. */
        public static Declared of(SpelledName name) {
            return new Declared(name, List.of(), Optional.empty());
        }

        /** The raw use of {@code type}, by its canonical name. */
        public static Declared of(TypeName type) {
            return of(SpelledName.of(type));
        }

        @Override
        public RenderedType render() {
            StringBuilder rendered = new StringBuilder();
            if (owner.isPresent()) {
                rendered.append(owner.get().render()).append('.').append(name.simpleName());
            } else {
                rendered.append(name);
            }
            if (!arguments.isEmpty()) {
                StringJoiner joined = new StringJoiner(", ", "<", ">");
                for (TypeUse argument : arguments) {
                    joined.add(argument.render().value());
                }
                rendered.append(joined);
            }
            return new RenderedType(rendered.toString());
        }
    }

    /** A use of a declared type parameter, identified by the declaration that owns it. */
    record Variable(@NonNull TypeParameterName name, @NonNull TypeParameterKey key) implements TypeUse {

        public Variable {
        }

        @Override
        public RenderedType render() {
            return new RenderedType(name.value());
        }
    }

    /** An array of another use. */
    record Array(@NonNull TypeUse component) implements TypeUse {

        public Array {
        }

        @Override
        public RenderedType render() {
            return component.render().array();
        }
    }

    /** A wildcard argument, with at most one of its two bounds present. */
    record Wildcard(@NonNull Optional<TypeUse> upperBound, @NonNull Optional<TypeUse> lowerBound) implements TypeUse {

        public Wildcard {
            if (upperBound.isPresent() && lowerBound.isPresent()) {
                throw new IllegalArgumentException("a wildcard declares at most one bound");
            }
        }

        /** An unbounded wildcard. */
        public static Wildcard unbounded() {
            return new Wildcard(Optional.empty(), Optional.empty());
        }

        @Override
        public RenderedType render() {
            if (upperBound.isPresent()) {
                return new RenderedType("? extends " + upperBound.get().render());
            }
            if (lowerBound.isPresent()) {
                return new RenderedType("? super " + lowerBound.get().render());
            }
            return new RenderedType("?");
        }
    }

    /** A use of a primitive type or of {@code void}, which its kind names. */
    record Primitive(@NonNull TypeKind kind) implements TypeUse {

        public Primitive {
        }

        /** The keyword of the type. */
        @Override
        public RenderedType render() {
            return new RenderedType(kind.name().toLowerCase(Locale.ROOT));
        }
    }
}
