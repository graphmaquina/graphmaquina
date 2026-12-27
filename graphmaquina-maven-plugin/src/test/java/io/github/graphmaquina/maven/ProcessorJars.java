package io.github.graphmaquina.maven;

import java.nio.file.Path;

/**
 * The names that the tests of the processor path give to jars and to the entries of one, and the version every manifest
 * declares.
 */
final class ProcessorJars {

    /** A jar whose manifest only names other jars, in the directory of a test. */
    static final Path PATHING = Path.of("pathing.jar");

    /** The directory of the jars a manifest names, beside the jar of that manifest. */
    static final Path LIB = Path.of("lib");

    /** The jar a path or a manifest names for the processor. */
    static final Path PROCESSOR = Path.of("processor.jar");

    /** The version of the format, which every manifest must declare. */
    static final String MANIFEST_VERSION = "1.0";

    private ProcessorJars() { }

    /** The entry a multi-release jar holds {@code file} under for {@code release} and later. */
    static ResourceName versioned(int release, ResourceName file) {
        return new ResourceName("META-INF/versions/" + release + '/' + file);
    }
}
