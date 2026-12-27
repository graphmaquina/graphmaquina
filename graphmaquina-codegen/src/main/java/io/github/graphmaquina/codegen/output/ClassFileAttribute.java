package io.github.graphmaquina.codegen.output;

import io.github.graphmaquina.codegen.name.SimpleName;
import java.util.Optional;

/**
 * The attributes of a class file that say where the declaration of its class lives, the only ones read. Each prints as
 * the name the Java Virtual Machine Specification gives it, which is the constant's in Pascal case.
 */
enum ClassFileAttribute {
    SOURCE_FILE, ENCLOSING_METHOD, INNER_CLASSES;

    private final SimpleName label = SimpleName.of(this);

    /** The attribute a class file names {@code spelling}, empty for one this reader skips. */
    static Optional<ClassFileAttribute> of(String spelling) {
        for (ClassFileAttribute attribute : values()) {
            if (attribute.label.value().equals(spelling)) {
                return Optional.of(attribute);
            }
        }
        return Optional.empty();
    }

    @Override
    public String toString() {
        return label.value();
    }
}
