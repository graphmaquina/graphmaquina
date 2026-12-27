package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;

/** The trees of the test resources, each the sources of one compilation. */
@RequiredArgsConstructor
enum SourceTree {

    /** The shop whose orders watch their items. */
    WATCH_OWNER("/watch-owner"),

    /** The third module: a set of the bookings of one jar and the payments of another, and its scenario. */
    THIRD_MODULE("/cross-module-third"),

    /** The machine {@code pay.Payments}. */
    PRODUCER("/cross-module-characterization/producer"),

    /** The bookings, which bind the payments of {@link #PRODUCER} as a sub-machine. */
    CONSUMER("/cross-module-characterization/consumer"),

    /** A set that holds those payments. */
    SHELF("/cross-module-characterization/shelf"),

    /** A class that uses nothing of {@link #PRODUCER}. */
    UNUSED("/cross-module-characterization/unused"),

    /** The bookings with a peer that names no class. */
    UNRESOLVABLE("/cross-module-characterization/unresolvable");

    private final String directory;

    /** The sources of this tree, read as {@link FixtureSources#read} reads one. */
    Map<TypeName, String> sources() {
        URL root = Objects.requireNonNull(SourceTree.class.getResource(directory),
                directory + " is not on the test classpath");
        try {
            return FixtureSources.read(Path.of(root.toURI()));
        } catch (URISyntaxException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
