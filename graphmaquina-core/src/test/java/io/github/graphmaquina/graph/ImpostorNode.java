package io.github.graphmaquina.graph;

/**
 * A user object that claims to equal the {@code String} node of the same id and hashes like it, so a graph whose
 * nodes are all strings accepts it as an edge endpoint and then stores it. Every call to its {@code equals} and
 * {@code hashCode} is written to a shared log.
 */
final class ImpostorNode {

    private final String text;
    private final String tag;
    private final StringBuilder log;

    ImpostorNode(int id, String tag, StringBuilder log) {
        this.text = GraphCorpus.text(id);
        this.tag = tag;
        this.log = log;
    }

    @Override
    public boolean equals(Object other) {
        log.append("e(").append(tag).append(',').append(other).append(')');
        return text.equals(other) || other instanceof ImpostorNode impostor && impostor.text.equals(text);
    }

    @Override
    public int hashCode() {
        log.append("h(").append(tag).append(')');
        return text.hashCode();
    }

    @Override
    public String toString() {
        return tag;
    }
}
