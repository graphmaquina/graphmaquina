package io.github.graphmaquina.codegen.emit;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;

/**
 * Derives the generated references container of a host and the symbol type names it encloses. A host is given by its
 * name within its package, as {@link TypeName#within} tells it, since only the declaration that was read knows where
 * the package ends and the names of nested types begin.
 *
 * <p>Every name normalized here must come out as a Java identifier that is neither a keyword nor a literal: one that
 * does not, such as {@code _1}, which normalizes to {@code 1}, is refused with an {@link IllegalArgumentException}.</p>
 */
public final class SymbolNames {

    private SymbolNames() {
    }

    /** Normalizes the host's name within its package, including any enclosing types, to PascalCase. */
    public static SimpleName hostName(SpelledName hostName) {
        return normalize(hostName.value());
    }

    /** The top-level references container for a host's name within its package. */
    public static SimpleName containerName(SpelledName hostName) {
        return new SimpleName(hostName(hostName) + "Refs");
    }

    /** The implementation type for a machine or set's name within its package. */
    public static SimpleName runtimeName(SpelledName nameWithinPackage) {
        return new SimpleName(hostName(nameWithinPackage) + "Runtime");
    }

    /**
     * Normalizes a member name to PascalCase without inventing collision escapes; {@code hostSimpleName} does not
     * take part in the result. The declaration collector rejects members that normalize to the same symbol or to
     * their references container.
     */
    public static SimpleName typeName(SimpleName hostSimpleName, MemberName memberName) {
        return normalize(memberName.value());
    }

    private static SimpleName normalize(String text) {
        StringBuilder result = new StringBuilder();
        boolean wordStart = true;
        for (int offset = 0; offset < text.length();) {
            int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint == '_' || codePoint == '.') {
                wordStart = true;
            } else {
                result.appendCodePoint(wordStart ? Character.toUpperCase(codePoint) : codePoint);
                wordStart = false;
            }
        }
        String normalized = result.toString();
        if (!javax.lang.model.SourceVersion.isIdentifier(normalized)
                || javax.lang.model.SourceVersion.isKeyword(normalized)) {
            throw new IllegalArgumentException("the name '" + text
                + "' does not normalize to a valid nonempty Java type identifier: '" + normalized + "'");
        }
        return new SimpleName(normalized);
    }
}
