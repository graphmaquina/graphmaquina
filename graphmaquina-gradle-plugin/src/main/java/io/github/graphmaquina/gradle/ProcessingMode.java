package io.github.graphmaquina.gradle;

/**
 * The modes of a {@code -proc:} compiler argument with which a compilation cannot take part. {@link #toString()}
 * answers the argument that asks for one, exactly as javac spells it.
 */
enum ProcessingMode {

    /** javac runs no annotation processor. */
    NONE,

    /** javac runs the annotation processors and writes no class. */
    ONLY;

    @Override
    public String toString() {
        return JoinedJavacOption.PROCESSING.toString() + Spelling.kebabCase(this);
    }
}
