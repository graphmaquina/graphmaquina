package io.github.graphmaquina.maven;

import lombok.RequiredArgsConstructor;

/**
 * The modules of the cross-module builds, by the directories that hold their sources: {@link #PRODUCER} and
 * {@link #CONSUMER} are the two sides of the two scenarios, and the other three those of the loans, whose reasons are a
 * module of their own.
 */
@RequiredArgsConstructor
enum CrossModuleSide {

    /** The payments and the items. */
    PRODUCER("producer"),

    /** The bookings, the orders, their set and {@code app.Scenario}. */
    CONSUMER("consumer"),

    /** The reasons of the loans, an enum and a detail, and no machine. */
    REFUSALS("refusals"),

    /** The loans, a machine that takes its reasons from {@link #REFUSALS}. */
    LOANS("loans"),

    /** The {@code app.Scenario} that has the loans refuse a request for each cause. */
    DESK("desk");

    private final String directory;

    @Override
    public String toString() {
        return directory;
    }
}
