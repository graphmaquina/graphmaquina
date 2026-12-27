package io.github.graphmaquina.dsl;

/** The messages of the DSL, or the start of one, that several test classes expect. */
final class RefusalTexts {

    static final String DOC_GRAPH_ALREADY_BUILT = "build() was already called on the graph Doc/DocStatus";
    /** Goes on with the class of the machine's transitions and the constant that is not one of them. */
    static final String FOREIGN_TRANSITION = "transition must belong to ";

    private RefusalTexts() { }
}
