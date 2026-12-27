package io.github.graphmaquina.maven;

import java.nio.file.Path;
import java.util.List;

/**
 * An option of the command line of Maven, with the file it names if it names one.
 *
 * @param words the option, then its value if it takes one
 */
record MavenOption(List<String> words) implements MavenArgument {

    /** Prints the debugging output of the build. */
    static final MavenOption DEBUG = new MavenOption(List.of("-X"));

    /** Builds the project in {@code directory}, whatever directory Maven is started in. */
    static MavenOption projectIn(Path directory) {
        return new MavenOption(List.of("-f", directory.resolve(MavenFixture.POM).toString()));
    }

    /** Reads the toolchains of the user from {@code file}. */
    static MavenOption userToolchains(Path file) {
        return new MavenOption(List.of("-t", file.toString()));
    }

    /** Reads the toolchains of the installation of Maven from {@code file}. */
    static MavenOption installationToolchains(Path file) {
        return new MavenOption(List.of("-gt", file.toString()));
    }
}
