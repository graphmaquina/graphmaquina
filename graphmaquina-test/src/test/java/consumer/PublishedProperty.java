package consumer;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import lombok.RequiredArgsConstructor;

/** The system properties that the Gradle task {@code publishedArtifactTest} sets for the tests it runs. */
@RequiredArgsConstructor
enum PublishedProperty {

    /** The directory of the guide's pages. */
    DOCS_PATH("docsPath"),
    /** The local Maven repository that holds the release under test. */
    ARTIFACT_REPOSITORY("artifactRepository"),
    /** The version of that release. */
    ARTIFACT_VERSION("artifactVersion"),
    /** The Gradle that builds the projects the tests write. */
    GRADLE_EXECUTABLE("gradleExecutable");

    private final String key;

    /** Returns its value. Fails when it is not set, which is how a test run by another task ends. */
    String value() {
        String value = System.getProperty(key);
        assertNotNull(value, "run this test through :graphmaquina-test:publishedArtifactTest; missing " + key);
        return value;
    }
}
