package io.github.graphmaquina.maven;

import lombok.RequiredArgsConstructor;

/** The two sides of the cross-module scenarios, by the directories that hold their sources. */
@RequiredArgsConstructor
enum CrossModuleSide {

    /** The payments and the items. */
    PRODUCER("producer"),

    /** The bookings, the orders, their set and {@code app.Scenario}. */
    CONSUMER("consumer");

    private final String directory;

    @Override
    public String toString() {
        return directory;
    }
}
