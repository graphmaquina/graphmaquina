package io.github.graphmaquina.processor.gen;

/** A string literal of a generated source that holds {@code text}; it prints as Java spells it, quotes included. */
record StringLiteral(String text) {

    @Override
    public String toString() {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
    }
}
