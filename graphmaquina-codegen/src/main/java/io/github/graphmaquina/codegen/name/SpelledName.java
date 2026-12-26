package io.github.graphmaquina.codegen.name;

import java.util.List;
import java.util.Optional;
import lombok.NonNull;

/**
 * The name of a type as a source spells it, simple or qualified by whatever is in scope there, which only its context
 * resolves to a {@link TypeName}. A canonical name spells its type as well: a class file spells no other.
 */
public record SpelledName(@NonNull String value) {

    /** The spelling of {@code type} by its canonical name. */
    public static SpelledName of(@NonNull TypeName type) {
        return new SpelledName(type.value());
    }

    /** The identifiers the dots separate. */
    public List<SimpleName> segments() {
        return Dotted.segments(value);
    }

    /** The first segment, which is what decides what the whole name means where it is spelled. */
    public SimpleName firstSegment() {
        return segments().get(0);
    }

    /** What precedes the last dot: the type or the package this name selects its last segment from. */
    public Optional<SpelledName> qualifier() {
        return value.indexOf('.') < 0 ? Optional.empty() : Optional.of(new SpelledName(Dotted.qualifierText(value)));
    }

    /** The name that selects {@code member} from the type or the package this name spells. */
    public SpelledName select(@NonNull SimpleName member) {
        return new SpelledName(value + '.' + member);
    }

    /** The name of the type alone, what follows the last dot. */
    public SimpleName simpleName() {
        return new SimpleName(Dotted.simpleText(value));
    }

    /** This name as the canonical one, for a spelling known to be that, such as every one of a class file. */
    public TypeName canonical() {
        return new TypeName(value);
    }

    @Override
    public String toString() {
        return value;
    }
}
