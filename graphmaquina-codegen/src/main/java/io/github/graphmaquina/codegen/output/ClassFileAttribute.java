package io.github.graphmaquina.codegen.output;

import java.util.Optional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** The attributes of a class file that say where the declaration of its class lives, the only ones read. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
enum ClassFileAttribute {
    SOURCE_FILE("SourceFile"),
    ENCLOSING_METHOD("EnclosingMethod"),
    INNER_CLASSES("InnerClasses");

    /** The name the Java Virtual Machine Specification gives the attribute. */
    private final String label;

    /** The attribute a class file names {@code spelling}, empty for one this reader skips. */
    static Optional<ClassFileAttribute> of(String spelling) {
        for (ClassFileAttribute attribute : values()) {
            if (attribute.label.equals(spelling)) {
                return Optional.of(attribute);
            }
        }
        return Optional.empty();
    }

    @Override
    public String toString() {
        return label;
    }
}
