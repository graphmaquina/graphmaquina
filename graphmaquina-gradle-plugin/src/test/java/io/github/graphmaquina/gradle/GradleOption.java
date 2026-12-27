package io.github.graphmaquina.gradle;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The options of the Gradle command line the tests build a fixture with, each as Gradle spells it. */
@Getter
@RequiredArgsConstructor
enum GradleOption implements BuildArgument {

    STACKTRACE("--stacktrace"),
    INFO("--info"),
    CONFIGURATION_CACHE("--configuration-cache"),
    REFRESH_DEPENDENCIES("--refresh-dependencies"),
    CONTINUE("--continue"),

    /** Leaves the task that follows it out of the build. */
    EXCLUDE_TASK("-x"),

    /** Of {@link FixtureTask#TASKS}: lists every task, those of no group included. */
    ALL("--all"),

    /** Of {@link FixtureTask#TASKS}: lists the tasks of the group that follows it alone. */
    GROUP("--group");

    private final String argument;
}
