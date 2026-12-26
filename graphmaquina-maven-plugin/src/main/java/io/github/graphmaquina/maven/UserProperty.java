package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * The name of a property that sets a parameter of maven-compiler-plugin from the command line, the JVM or the
 * {@code <properties>} of a POM. It is no {@link CompilerParameter}: the two name one setting differently, and a
 * property looked up under the name of a parameter is never found.
 *
 * @param value the name, such as {@code maven.compiler.release}
 */
record UserProperty(@NonNull String value) {

    /** The default maven-compiler-plugin gives {@code <encoding>}, which is bound to a property of its own. */
    static final UserProperty SOURCE_ENCODING = new UserProperty("project.build.sourceEncoding");

    @Override
    public String toString() {
        return value;
    }
}
