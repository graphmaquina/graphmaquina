package io.github.graphmaquina.processor.gen;

import io.github.graphmaquina.codegen.name.VariableName;

/** A block tag of a documentation comment, which prints as the comment spells it. */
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
}
