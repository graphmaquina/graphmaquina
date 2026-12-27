package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * The type of a toolchain, which {@code toolchains.xml} may name freely.
 *
 * @param value the type, as that file spells it
 */
record ToolchainType(@NonNull String value) {

    /** The type a compilation of Java sources selects, and the generator runs on. */
    static final ToolchainType JDK = new ToolchainType("jdk");

    /** Names, in a message, the toolchain of this type that maven-toolchains-plugin selected. */
    String describeSelected() {
        return "the " + value + " toolchain selected for this build";
    }

    @Override
    public String toString() {
        return value;
    }
}
