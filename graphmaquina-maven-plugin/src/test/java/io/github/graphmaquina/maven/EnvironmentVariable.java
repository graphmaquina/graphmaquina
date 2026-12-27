package io.github.graphmaquina.maven;

/** The environment variables the tests set for a process they start, each constant named as its variable is. */
enum EnvironmentVariable {

    HOME,
    JAVA_HOME,
    /** Keeps {@code mvn} from reading any {@code mavenrc} file. */
    MAVEN_SKIP_RC,
    PATH
}
