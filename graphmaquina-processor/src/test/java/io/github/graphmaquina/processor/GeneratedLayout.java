package io.github.graphmaquina.processor;

/** How the lines of a generated source start, for the assertions that read several of them in one text. */
final class GeneratedLayout {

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
