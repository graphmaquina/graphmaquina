package io.github.graphmaquina.runtime;

/** An identity value whose {@code toString()} throws. */
record BrokenId(String id) {
    @Override
    public String toString() {
        throw new IllegalStateException("no text for " + id);
    }
}
