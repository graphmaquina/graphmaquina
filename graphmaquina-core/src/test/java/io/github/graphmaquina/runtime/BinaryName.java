package io.github.graphmaquina.runtime;

/**
 * The binary name of a class, as {@link Class#getName()} gives it, of a class that need not be loaded.
 *
 * @param value the name, with dots between its packages
 */
record BinaryName(String value) implements Comparable<BinaryName> {

    static BinaryName of(Class<?> type) {
        return new BinaryName(type.getName());
    }

    /** The name of the class that a class file, or the log of the JVM, writes with slashes. */
    static BinaryName ofSlashed(String name) {
        return new BinaryName(name.replace('/', '.'));
    }

    @Override
    public int compareTo(BinaryName other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
