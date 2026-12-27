package io.github.graphmaquina.gradle;

/**
 * The kinds of debugging information that a {@code -g:} option of javac names. {@link #toString()} answers the word
 * for one in a {@link DebugList}.
 */
enum DebugItem {

    /** The {@code LineNumberTable} attribute. */
    LINES,

    /** The {@code LocalVariableTable} attribute. */
    VARS,

    /** The {@code SourceFile} attribute. */
    SOURCE;

    @Override
    public String toString() {
        return Spelling.kebabCase(this).toString();
    }
}
