package io.github.graphmaquina.processor;

/** How the lines of a generated source start, for the assertions that read them, and one that several tests expect. */
final class GeneratedLayout {

    /** The declaration of the companion of {@link Fixtures#LIBRARY}. */
    static final String LIBRARY_COMPANION = "public final class LibraryRuntime implements Library";

    private GeneratedLayout() { }

    /** The line break and the start of the next line of code, {@code spaces} from the margin. */
    static String codeLine(int spaces) {
        return "\n" + " ".repeat(spaces);
    }

    /** The line break and the start of the next line of a comment, whose asterisk is {@code spaces} from the margin. */
    static String commentLine(int spaces) {
        return codeLine(spaces) + "* ";
    }
}
