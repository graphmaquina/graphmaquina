package io.github.graphmaquina.codegen.name;

import java.util.List;
import lombok.NonNull;

/** The name of a package. The unnamed package is {@link #UNNAMED}, whose text is empty. */
public record PackageName(@NonNull String value) {

    public static final PackageName UNNAMED = new PackageName("");
    public static final PackageName JAVA_LANG = of(Object.class);

    /** The package of {@code type}. */
    public static PackageName of(@NonNull Class<?> type) {
        return new PackageName(type.getPackageName());
    }

    /** The package {@code segments} name, joined by dots; none name the unnamed package. */
    public static PackageName of(@NonNull List<SimpleName> segments) {
        return new PackageName(Dotted.joinedText(segments));
    }

    /** The identifiers the dots separate, none for the unnamed package. */
    public List<SimpleName> segments() {
        return isUnnamed() ? List.of() : Dotted.segments(value);
    }

    public boolean isUnnamed() {
        return value.isEmpty();
    }

    /** The canonical name of the top-level type {@code type} of this package. */
    public TypeName type(@NonNull SimpleName type) {
        return new TypeName(isUnnamed() ? type.value() : value + '.' + type);
    }

    /** This package as a diagnostic names it: {@code package pay}, or {@code the unnamed package}. */
    public String describe() {
        return isUnnamed() ? "the unnamed package" : "package " + value;
    }

    @Override
    public String toString() {
        return value;
    }
}
