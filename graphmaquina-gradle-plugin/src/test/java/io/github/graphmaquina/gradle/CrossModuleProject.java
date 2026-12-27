package io.github.graphmaquina.gradle;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.nio.file.Path;

/**
 * The projects of the cross-module builds, each in the directory of its name under the root project.
 * {@link #PRODUCER} and {@link #CONSUMER} are also the two sides {@link PluginFixture#crossModuleSources} reads.
 */
@Getter
@RequiredArgsConstructor
enum CrossModuleProject {

    /** The payments and the items. */
    PRODUCER("producer"),

    /** The bookings, the orders, their set and the program that runs both scenarios. */
    CONSUMER("consumer"),

    /** The enums of the payments, once a test moves them out of the producer. */
    DOMAIN("domain"),

    /** A consumer of the producer that uses nothing of it. */
    UNUSED("unused"),

    /** The same, which also depends on {@link #DOMAIN}. */
    FIXED("fixed");

    private final String directory;

    /** The path under the root project of {@code file}, which is relative to this one. */
    Path file(Path file) {
        return Path.of(directory).resolve(file);
    }
}
