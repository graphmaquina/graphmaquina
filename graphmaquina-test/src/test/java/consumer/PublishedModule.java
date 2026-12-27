package consumer;

import java.nio.file.Path;
import java.util.Optional;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * The modules a release publishes, listed once for the tests that walk the published artifacts, so that a module
 * added here is visited by every one of them. Each module ships a POM and a binary, a sources and a javadoc jar to
 * the local repository that the Gradle task of those tests publishes to before they start.
 */
@Getter
@RequiredArgsConstructor
enum PublishedModule {

    CORE("graphmaquina-core", Optional.of("io.github.graphmaquina.core")),
    CODEGEN("graphmaquina-codegen", Optional.of("io.github.graphmaquina.codegen")),
    PROCESSOR("graphmaquina-processor", Optional.of("io.github.graphmaquina.processor")),
    TEST("graphmaquina-test", Optional.of("io.github.graphmaquina.test")),
    MAVEN_PLUGIN("graphmaquina-maven-plugin", Optional.of("io.github.graphmaquina.maven")),
    GRADLE_PLUGIN("graphmaquina-gradle-plugin", Optional.empty());

    private final String artifactId;

    /** What its jar has to declare; the Gradle plugin's build configures no name, so it is empty. */
    private final Optional<String> automaticModuleName;

    /** The path that {@code artifact} of this module has in the local repository, whether it is there or not. */
    Path file(Artifact artifact) {
        String version = PublishedProperty.ARTIFACT_VERSION.value();
        return Path.of(PublishedProperty.ARTIFACT_REPOSITORY.value(), "io/github/graphmaquina", artifactId, version,
                artifactId + "-" + version + artifact.suffix());
    }
}
