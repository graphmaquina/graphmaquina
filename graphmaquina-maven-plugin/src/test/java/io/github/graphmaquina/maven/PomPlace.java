package io.github.graphmaquina.maven;

import lombok.NonNull;

/**
 * A text the POM of a fixture holds exactly once, where a test edits it: one {@code it/basic/pom.xml} comes with, or
 * one the test wrote there before. The text a test writes in its place is a {@code String}, so the two cannot be
 * swapped.
 *
 * @param text the text, spelled as the POM spells it, line breaks and indentation included
 */
record PomPlace(@NonNull String text) {

    /** The release both compilations compile at, in the configuration the compiler gives all of its executions. */
    static final PomPlace RELEASE = new PomPlace("<release>21</release>");

    /** The encoding of the sources of the project. */
    static final PomPlace SOURCE_ENCODING =
            new PomPlace("<project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>");

    /** The version of Lombok, the last of the properties of the project. */
    static final PomPlace LOMBOK_VERSION = new PomPlace("<lombok.version>1.18.48</lombok.version>");

    /** The start of the configuration of the execution that compiles the main sources. */
    static final PomPlace MAIN_COMPILATION =
            new PomPlace("<id>default-compile</id>\n            <configuration>");

    /** The start of the configuration of the execution that compiles the test sources. */
    static final PomPlace TEST_COMPILATION =
            new PomPlace("<id>default-testCompile</id>\n            <configuration>");

    /** The end of the manifest argument of the compilation of {@code sourceSet}, which its other arguments follow. */
    static PomPlace manifestArgument(SourceSet sourceSet) {
        return new PomPlace("graphmaquina/" + sourceSet + "/annotation-manifest.json</arg>");
    }

    @Override
    public String toString() {
        return text;
    }
}
