package io.github.graphmaquina.codegen.source;

import io.github.graphmaquina.codegen.name.MemberName;
import java.util.List;
import lombok.NonNull;

/**
 * Derives the logical name of a property from the accessor that declares it.
 *
 * <p>A {@code get} or {@code is} prefix followed by an upper-case letter is removed and the JavaBeans
 * decapitalization is applied to what remains: a name whose first two letters are upper-case keeps them, so
 * {@code getURL} exports {@code URL}, and any other name lowers its first letter. A fluent reader that spells
 * no prefix goes through the same decapitalization, so {@code total} keeps its name while {@code Total} exports
 * {@code total}.</p>
 */
public final class PropertyNames {

    /** The prefix of a reader, as JavaBeans spells it. */
    public static final String GETTER_PREFIX = "get";
    /** The prefix of a reader of a boolean, as JavaBeans spells it. */
    public static final String BOOLEAN_GETTER_PREFIX = "is";

    private PropertyNames() {
    }

    /** The logical property name {@code getter} declares. */
    public static MemberName fromGetter(@NonNull MemberName getter) {
        String name = getter.value();
        for (String prefix : List.of(GETTER_PREFIX, BOOLEAN_GETTER_PREFIX)) {
            if (name.startsWith(prefix) && name.length() > prefix.length()
                    && Character.isUpperCase(name.charAt(prefix.length()))) {
                name = name.substring(prefix.length());
                break;
            }
        }
        if (name.length() > 1 && Character.isUpperCase(name.charAt(0))
                && Character.isUpperCase(name.charAt(1))) {
            return new MemberName(name);
        }
        return new MemberName(Character.toLowerCase(name.charAt(0)) + name.substring(1));
    }
}
