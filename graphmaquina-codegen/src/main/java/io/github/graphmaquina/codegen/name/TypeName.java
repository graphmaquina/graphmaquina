package io.github.graphmaquina.codegen.name;

import java.util.List;
import lombok.NonNull;

/**
 * The canonical name of a class or an interface, such as {@code pay.Orders.Line}: the one name of a type that both the
 * published index and the diagnostics use. It does not say where its package ends, so an operation that depends on that
 * asks for a top-level type, whose package ends at the last dot, or for the package.
 */
public record TypeName(@NonNull String value) implements Comparable<TypeName> {

    /** The canonical name of {@code type}, which must have one: no local or anonymous class. */
    public static TypeName of(@NonNull Class<?> type) {
        return new TypeName(type.getCanonicalName());
    }

    /** The name {@code segments} spell, joined by dots. */
    public static TypeName of(@NonNull List<SimpleName> segments) {
        return new TypeName(Dotted.joinedText(segments));
    }

    /** The identifiers the dots separate, the package's and the types' alike. */
    public List<SimpleName> segments() {
        return Dotted.segments(value);
    }

    /** The first segment, which is what decides, in a source, whether the whole name can be written there. */
    public SimpleName firstSegment() {
        return segments().get(0);
    }

    /** The name of the type alone, what follows the last dot. */
    public SimpleName simpleName() {
        return new SimpleName(Dotted.simpleText(value));
    }

    /** The name of the member type {@code member} of this type. */
    public TypeName member(@NonNull SimpleName member) {
        return new TypeName(value + '.' + member);
    }

    /** The name of the type that declares this one, a member type. */
    public TypeName declaringType() {
        return new TypeName(Dotted.qualifierText(value));
    }

    /** The package of this type, a top-level type. */
    public PackageName topLevelPackage() {
        return new PackageName(Dotted.qualifierText(value));
    }

    /**
     * The name of this type without {@code owner}, the package that declares it, which for a nested type keeps the
     * names of the types around it, such as {@code Orders.Line}: what a source of that package spells.
     *
     * @throws IllegalArgumentException if the package is a named one and this name does not start with it
     */
    public SpelledName within(@NonNull PackageName owner) {
        if (owner.isUnnamed()) {
            return SpelledName.of(this);
        }
        if (!value.startsWith(owner.value() + '.')) {
            throw new IllegalArgumentException(value + " is not declared in package " + owner);
        }
        return new SpelledName(value.substring(owner.value().length() + 1));
    }

    /** The binary name of this type, a top-level type, whose two names are one. */
    public BinaryName topLevelBinaryName() {
        return new BinaryName(value);
    }

    /** Where the source of this type, a top-level type, stands below its source root. */
    public RelativePath sourceFile() {
        return new RelativePath(value.replace('.', '/') + FileKind.JAVA_SOURCE);
    }

    /** This name as {@link FoldedName} compares it. */
    public FoldedName folded() {
        return FoldedName.of(value);
    }

    @Override
    public int compareTo(TypeName other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
