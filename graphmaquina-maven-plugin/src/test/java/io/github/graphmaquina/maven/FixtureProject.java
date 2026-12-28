package io.github.graphmaquina.maven;

import io.github.graphmaquina.maven.Coordinates.ArtifactId;
import java.nio.file.Path;
import lombok.AccessLevel;
import lombok.Getter;

/** The projects the fixtures write: the resource each POM is read from, the directory and the name of the artifact. */
@Getter(AccessLevel.PACKAGE)
enum FixtureProject {

    /** The project every fixture starts from. */
    BASIC("/it/basic/pom.xml", "fixture project ñ", "fixture"),

    /** The project that depends on the installed jar of {@link #BASIC}. */
    CONSUMER("/it/consumer/pom.xml", "consumer project ñ", "consumer"),

    /** The one module of a parent. */
    MODULE("/it/module/pom.xml", "app"),

    /** The producer of the reactor of the cross-module scenarios. */
    REACTOR_PRODUCER("/it/reactor/producer/pom.xml", CrossModuleProject.PRODUCER),

    /** The consumer of the reactor of the cross-module scenarios. */
    REACTOR_CONSUMER("/it/reactor/consumer/pom.xml", CrossModuleProject.CONSUMER),

    /** The module of the reasons of the loans, which has no parent. */
    REFUSALS("/it/reasons/refusals/pom.xml", CrossModuleProject.REFUSALS),

    /** The module of the machine of the loans. */
    LOANS("/it/reasons/loans/pom.xml", CrossModuleProject.LOANS),

    /** The module of the program that reads the refusals of the loans. */
    DESK("/it/reasons/desk/pom.xml", CrossModuleProject.DESK);

    /** The directory Maven writes what it builds into, relative to the project directory. */
    static final Path TARGET = Path.of("target");

    /** The test resource the POM of this project is read from. */
    private final String pom;

    /** The name of the directory this project is written to. */
    private final String directory;

    /** The name of the artifact this project builds. */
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

    /** A module of a cross-module reactor, whose artifact is named after the directory of its sources. */
    FixtureProject(String pom, CrossModuleProject project) {
        this(pom, project.toString());
    }

    /** The jar the {@code package} phase of this project writes, relative to the project directory. */
    Path jar() {
        return TARGET.resolve(artifactId + "-1.0.0.jar");
    }
}
