package io.github.graphmaquina.maven;

import lombok.NonNull;
import org.apache.maven.artifact.Artifact;

/**
 * The group and the name of an artifact, whatever its version. Its text is {@code group:artifact}, which is also the
 * key the project model files a plugin under.
 *
 * @param group the group, as its {@code groupId} spells it
 * @param artifact the name in that group, as its {@code artifactId} spells it
 */
record Coordinates(@NonNull GroupId group, @NonNull ArtifactId artifact) {

    /** The plugin whose executions run javac. */
    static final Coordinates COMPILER_PLUGIN =
        new Coordinates(new GroupId("org.apache.maven.plugins"), new ArtifactId("maven-compiler-plugin"));

    /** This plugin, in the group of every artifact of GraphMaquina. */
    static final Coordinates STATEGRAPH_PLUGIN =
        new Coordinates(new GroupId("io.github.graphmaquina"), new ArtifactId("graphmaquina-maven-plugin"));

    /** The coordinates of an artifact Maven resolved. */
    static Coordinates of(Artifact resolved) {
        return new Coordinates(new GroupId(resolved.getGroupId()), new ArtifactId(resolved.getArtifactId()));
    }

    @Override
    public String toString() {
        return group + ":" + artifact;
    }

    /**
     * A {@code groupId}, which is no {@link ArtifactId}.
     *
     * @param value the group
     */
    record GroupId(@NonNull String value) {

        @Override
        public String toString() {
            return value;
        }
    }

    /**
     * An {@code artifactId}, which is no {@link GroupId}.
     *
     * @param value the name of the artifact in its group
     */
    record ArtifactId(@NonNull String value) {

        @Override
        public String toString() {
            return value;
        }
    }
}
