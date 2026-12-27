package io.github.graphmaquina.maven;

import java.nio.file.Path;
import lombok.RequiredArgsConstructor;

/** The system properties the Gradle test task sets and these tests cannot run without. */
@RequiredArgsConstructor
enum BuildProperty {

    /** The file repository the Gradle build publishes every StateGraph artifact of this version to. */
    FIXTURE_REPOSITORY("graphmaquina.fixtureRepository"),

    /** The one local repository of every fixture build of this module; never the developer's {@code ~/.m2}. */
    LOCAL_REPOSITORY("graphmaquina.mavenLocalRepository"),

    /** The version every StateGraph artifact of the fixture repository is published under. */
    VERSION("graphmaquina.version"),

    /** The directory of the sources of the cross-module scenarios. */
    CROSS_MODULE("graphmaquina.crossModule");

    private final String spelling;

    /**
     * What the test task gave this property.
     *
     * @throws IllegalStateException if it is not set
     */
    String value() {
        String value = System.getProperty(spelling);
        if (value == null) {
            throw new IllegalStateException(spelling + " is not set; run these tests through"
                    + " ./gradlew :graphmaquina-maven-plugin:test");
        }
        return value;
    }

    /**
     * The directory this property names.
     *
     * @throws IllegalStateException if it is not set
     */
    Path path() {
        return Path.of(value());
    }
}
