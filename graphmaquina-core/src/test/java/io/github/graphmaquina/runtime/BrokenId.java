package io.github.graphmaquina.runtime;

/** An identity value whose {@code toString()} throws. */
record BrokenId(String id) {
    /** Identified by its number. */
    BrokenId(int number) {
        this(String.valueOf(number));
    }

    @Override
    public String toString() {
        throw new IllegalStateException("no text for " + id);
    }
}
