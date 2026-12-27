package io.github.graphmaquina.maven;

import java.nio.file.Path;

/** The names that the tests of the processor path give to jars and to the entries of one. */
final class ProcessorJars {

    /** A jar whose manifest only names other jars, in the directory of a test. */
    static final Path PATHING = Path.of("pathing.jar");

    private ProcessorJars() { }

    /** The entry a multi-release jar holds {@code file} under for {@code release} and later. */
    static ResourceName versioned(int release, ResourceName file) {
        return new ResourceName("META-INF/versions/" + release + '/' + file);
    }
}
