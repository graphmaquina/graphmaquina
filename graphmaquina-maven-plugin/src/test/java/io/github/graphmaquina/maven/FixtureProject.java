package io.github.graphmaquina.maven;

import io.github.graphmaquina.maven.Coordinates.ArtifactId;
import java.nio.file.Path;

/** The projects the fixtures write: the resource each POM is read from, the directory and the name of the artifact. */
enum FixtureProject {

    /** The project every fixture starts from. */
    BASIC("/it/basic/pom.xml", "fixture project ñ", "fixture"),

    /** The project that depends on the installed jar of {@link #BASIC}. */
    CONSUMER("/it/consumer/pom.xml", "consumer project ñ", "consumer"),

    /** The one module of a parent. */
    MODULE("/it/module/pom.xml", "app"),

    /** The producer of the reactor of the cross-module scenarios. */
    REACTOR_PRODUCER("/it/reactor/producer/pom.xml", CrossModuleSide.PRODUCER),

    /** The consumer of the reactor of the cross-module scenarios. */
    REACTOR_CONSUMER("/it/reactor/consumer/pom.xml", CrossModuleSide.CONSUMER);

    /** The directory Maven writes what it builds into, relative to the project directory. */
    static final Path TARGET = Path.of("target");

    private final String pom;
    private final String directory;
    private final ArtifactId artifactId;

    FixtureProject(String pom, String directory, String artifactId) {
        this.pom = pom;
        this.directory = directory;
        this.artifactId = new ArtifactId(artifactId);
    }

    /** A module, whose directory is named after its artifact. */
    FixtureProject(String pom, String artifactId) {
        this(pom, artifactId, artifactId);
    }

    /** A module of the reactor, whose artifact is named after the side of the scenarios it holds. */
    FixtureProject(String pom, CrossModuleSide side) {
        this(pom, side.toString());
    }

    /** The test resource the POM of this project is read from. */
    String pom() {
        return pom;
    }

    /** The name of the directory this project is written to. */
    String directory() {
        return directory;
    }

    /** The name of the artifact this project builds. */
    ArtifactId artifactId() {
        return artifactId;
    }

    /** The jar the {@code package} phase of this project writes, relative to the project directory. */
    Path jar() {
        return TARGET.resolve(artifactId + "-1.0.0.jar");
    }
}
