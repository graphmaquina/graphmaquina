package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.VariableName;

/** A block tag of a documentation comment, which prints as the comment spells it, and the inline tags of its texts. */
sealed interface DocTag permits DocTag.Param, DocTag.Return {

    /** What the parameter {@code name} is. */
    record Param(VariableName name, String description) implements DocTag {

        @Override
        public String toString() {
            return "@param " + name + " " + description;
        }
    }

    /** What the method answers. */
    record Return(String description) implements DocTag {

        @Override
        public String toString() {
            return "@return " + description;
        }
    }

    /** {@code source} as code inside a text. */
    static String renderCode(String source) {
        return "{@code " + source + "}";
    }

    /** A link to {@code type}, as the file writes it, inside a text. */
    static String renderLink(SpelledName type) {
        return "{@link " + type + "}";
    }
}
