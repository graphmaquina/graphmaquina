package io.github.graphmaquina.gradle;

import org.gradle.testkit.runner.BuildResult;

import java.util.EnumMap;
import java.util.Map;

/**
 * What the build script of a fixture prints for a test to read. {@link #FILE_ARGUMENTS_READ} stands alone on its line;
 * every other is the key of a line {@code KEY=value}.
 */
enum PrintedMark {

    /** Printed by {@link FixtureTask#PRINT_GENERATOR_LAUNCHER}. */
    GENERATOR_LAUNCHER,
    GENERATOR_LANGUAGE_VERSION,
    TOOLCHAIN_LAUNCHER,
    COMPILER_HOME,
    DAEMON_JAVA_HOME,
    DAEMON_LANGUAGE_VERSION,

    /** Printed by {@link FixtureTask#PRINT_EXTRA_GENERATION}. */
    EXTRA_PARTICIPATES,
    EXTRA_LOCATIONS,

    /** Printed by {@link FixtureTask#PRINT_GENERATOR_CLASSPATHS}. */
    EXTRA_CLASSPATH,
    MAIN_CLASSPATH,

    /** Printed by an argument provider of the main compilation whenever it runs. */
    FILE_ARGUMENTS_READ;

    /** The values {@code result} printed, by their keys; any other line is passed over. */
    static Map<PrintedMark, String> valuesIn(BuildResult result) {
        Map<PrintedMark, String> reported = new EnumMap<>(PrintedMark.class);
        for (String line : result.getOutput().lines().toList()) {
            for (PrintedMark key : values()) {
                if (line.startsWith(key + "=")) {
                    reported.put(key, line.substring(key.name().length() + 1));
                }
            }
        }
        return reported;
    }
}
