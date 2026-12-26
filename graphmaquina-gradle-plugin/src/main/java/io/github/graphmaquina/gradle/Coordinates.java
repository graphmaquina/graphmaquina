package io.github.graphmaquina.gradle;

import lombok.NonNull;

/**
 * The group and the name of a module, which a dependency declares it by. Each has a type of its own, so the two cannot
 * trade places. {@link #toString()} answers {@code group:name}.
 */
record Coordinates(@NonNull Group group, @NonNull Name name) {

    /** The group every module of the library is published in. */
    private static final Group LIBRARY = new Group("io.github.graphmaquina");

    /**
     * The generator, the default dependency of the {@code graphmaquinaGenerator} configuration. The publication of
     * {@code graphmaquina-codegen} owns these coordinates.
     */
    static final Coordinates GENERATOR = new Coordinates(LIBRARY, new Name("graphmaquina-codegen"));

    /**
     * The annotation processor a source set declares to take part. The publication of {@code graphmaquina-processor}
     * owns these coordinates.
     */
    static final Coordinates PROCESSOR = new Coordinates(LIBRARY, new Name("graphmaquina-processor"));

    @Override
    public String toString() {
        return group + ":" + name;
    }

    /** The group of a module. */
    record Group(@NonNull String value) {

        @Override
        public String toString() {
            return value;
        }
    }

    /** The name of a module in its group, the artifact id of a Maven repository. */
    record Name(@NonNull String value) {

        @Override
        public String toString() {
            return value;
        }
    }
}
