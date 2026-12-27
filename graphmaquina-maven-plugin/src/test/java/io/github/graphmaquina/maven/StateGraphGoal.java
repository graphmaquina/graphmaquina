package io.github.graphmaquina.maven;

import java.util.List;
import lombok.RequiredArgsConstructor;

/** The goals of graphmaquina-maven-plugin the tests run, as its descriptor names them. */
@RequiredArgsConstructor
enum StateGraphGoal {

    GENERATE("generate"),
    PREPARE("prepare"),
    COMPLETE("complete"),
    GENERATE_TEST("generate-test"),
    EXPORT_DOT("export-dot"),
    EXPORT_DOT_TEST("export-dot-test"),
    LIST_EXPORTS("list-exports");

    private final String spelling;

    /** This goal under the prefix a user types, which Maven resolves only in a project that declares the plugin. */
    MavenArgument byPrefix() {
        return () -> List.of("graphmaquina:" + spelling);
    }

    /** This goal under the coordinates of the plugin and its version, which Maven resolves in any project. */
    MavenArgument byCoordinates() {
        return () -> List.of("io.github.graphmaquina:graphmaquina-maven-plugin:" + BuildProperty.VERSION.value() + ':'
                + spelling);
    }
}
