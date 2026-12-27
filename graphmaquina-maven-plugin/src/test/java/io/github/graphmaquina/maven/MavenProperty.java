package io.github.graphmaquina.maven;

import java.nio.file.Path;
import java.util.List;
import lombok.RequiredArgsConstructor;

/** The properties the tests set on the command line of Maven, by the names Maven and its plugins read them under. */
@RequiredArgsConstructor
enum MavenProperty {

    /** The {@code java} the generator runs under. */
    JAVA_EXECUTABLE("graphmaquina.javaExecutable"),
    LOCAL_REPOSITORY("maven.repo.local"),
    SKIP_MAIN("maven.main.skip"),
    SKIP_TEST("maven.test.skip"),
    COMPILER_EXECUTABLE("maven.compiler.executable"),
    COMPILER_FAIL_ON_ERROR("maven.compiler.failOnError"),
    COMPILER_FORCE_LEGACY_JAVAC_API("maven.compiler.forceLegacyJavacApi"),
    COMPILER_FORK("maven.compiler.fork"),
    COMPILER_OUTPUT_DIRECTORY("maven.compiler.outputDirectory"),
    COMPILER_PROC("maven.compiler.proc"),
    COMPILER_USE_INCREMENTAL_COMPILATION("maven.compiler.useIncrementalCompilation");

    private final String spelling;

    /** The argument that gives this property {@code value}. */
    MavenArgument set(String value) {
        return () -> List.of("-D" + spelling + '=' + value);
    }

    /** The argument that has this property name {@code file}, a file or a directory. */
    MavenArgument set(Path file) {
        return set(file.toString());
    }

    /** The argument that turns this property on or off. */
    MavenArgument set(boolean on) {
        return set(String.valueOf(on));
    }
}
