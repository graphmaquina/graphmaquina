package io.github.graphmaquina.maven;

import lombok.RequiredArgsConstructor;
import org.apache.maven.toolchain.Toolchain;

import java.nio.file.Path;
import java.util.Optional;

/** The tools of a JDK this plugin looks for, in a toolchain or in the {@code bin} directory of the JDK. */
@RequiredArgsConstructor
enum JdkTool {

    /** The launcher the generator runs under. */
    JAVA("java"),

    /** The compiler, which a runtime that is not a JDK lacks. */
    JAVAC("javac");

    private final String spelling;

    /** This tool of {@code toolchain}; empty when the toolchain provides none. */
    Optional<Executable> in(Toolchain toolchain) {
        return Optional.ofNullable(toolchain.findTool(spelling)).map(Executable::new);
    }

    /** The file of this tool in the JDK at {@code home}, named as this operating system names an executable. */
    Path in(Path home) {
        return home.resolve("bin").resolve(Jdk.WINDOWS ? spelling + Jdk.EXECUTABLE_SUFFIX : spelling);
    }
}
