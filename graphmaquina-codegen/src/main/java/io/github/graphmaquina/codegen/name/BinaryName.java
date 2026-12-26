package io.github.graphmaquina.codegen.name;

import lombok.NonNull;

/**
 * The binary name of a class or an interface, such as {@code pay.Orders$Line}: the one a class loader takes and a class
 * file states, with dots for its slashes.
 */
public record BinaryName(@NonNull String value) {

    /** The binary name of {@code type}. */
    public static BinaryName of(@NonNull Class<?> type) {
        return new BinaryName(type.getName());
    }

    /** Where the class file of this type stands below its class output. */
    public RelativePath classFile() {
        return new RelativePath(value.replace('.', '/') + FileKind.CLASS_FILE);
    }

    @Override
    public String toString() {
        return value;
    }
}
