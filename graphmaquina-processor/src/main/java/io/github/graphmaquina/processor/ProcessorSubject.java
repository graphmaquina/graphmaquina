package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.internal.Subject;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import java.util.Locale;

/**
 * What a diagnostic of the processor is about where the generator writes none alike, which {@link Subject} holds. The
 * words of a constant are its own: {@code the member type}.
 */
enum ProcessorSubject {
    PACKAGE, MEMBER_TYPE, CONSTANT, COMPANION, GENERATED_RUNTIME, ANNOTATION_TYPE;

    /** The words alone, before a name. */
    String describe() {
        return "the " + words();
    }

    String describe(SpelledName name) {
        return describe() + " " + name;
    }

    String describe(SimpleName name) {
        return describe() + " " + name;
    }

    String describe(TypeName name) {
        return describe() + " " + name;
    }

    /** The same subject where the diagnostic has named it already: {@code that member type}. */
    String describeAgain() {
        return "that " + words();
    }

    private String words() {
        return name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
