package io.github.graphmaquina.maven;

import java.util.List;
import lombok.RequiredArgsConstructor;

/** The phases the tests run a build up to, or bind an execution to, as Maven spells them. */
@RequiredArgsConstructor
enum MavenPhase implements MavenArgument {

    GENERATE_SOURCES("generate-sources"),
    PROCESS_SOURCES("process-sources"),
    COMPILE("compile"),
    GENERATE_TEST_SOURCES("generate-test-sources"),
    TEST_COMPILE("test-compile"),
    PACKAGE("package"),
    INSTALL("install"),
    /** A phase of the site lifecycle, which a build of the default lifecycle never reaches. */
    PRE_SITE("pre-site");

    private final String spelling;

    @Override
    public List<String> words() {
        return List.of(spelling);
    }

    @Override
    public String toString() {
        return spelling;
    }
}
