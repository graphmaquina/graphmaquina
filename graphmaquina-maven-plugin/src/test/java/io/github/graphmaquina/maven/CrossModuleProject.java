package io.github.graphmaquina.maven;

import lombok.RequiredArgsConstructor;

/**
 * The projects of the cross-module builds, by the directories that hold their sources: {@link #PRODUCER} and
 * {@link #CONSUMER} are the two sides of the two scenarios, and the other three those of the loans, whose reasons are a
 * project of their own.
 */
@RequiredArgsConstructor
enum CrossModuleProject {

    /** The payments and the items. */
    PRODUCER("producer"),

    /** The bookings, the orders, their set and {@code app.Scenario}. */
    CONSUMER("consumer"),

    /** The reasons of the loans, an enum and a detail, and no machine. */
    REFUSALS("refusals"),

    /** The loans, a machine that takes its reasons from {@link #REFUSALS}. */
    LOANS("loans"),

    /** The program that has a guard, a {@code Reject}, a policy and the terminal state of the loans refuse. */
    DESK("desk");

    private final String directory;

    @Override
    public String toString() {
        return directory;
    }
}
