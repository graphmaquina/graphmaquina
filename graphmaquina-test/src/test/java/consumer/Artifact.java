package consumer;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The files that a release has for a module, each by what follows the version in its name. */
@Getter
@RequiredArgsConstructor
enum Artifact {

    JAR(".jar"),
    SOURCES("-sources.jar"),
    JAVADOC("-javadoc.jar"),
    POM(".pom"),
    GRADLE_METADATA(".module");

    private final String suffix;
}
