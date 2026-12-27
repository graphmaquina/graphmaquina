package io.github.graphmaquina.maven;

import org.apache.maven.toolchain.Toolchain;

import java.nio.file.Path;
import java.util.Optional;

/** The tools of a JDK this plugin looks for, in a toolchain or in the {@code bin} directory of the JDK. */
enum JdkTool {

    /** The launcher the generator runs under. */
    JAVA,

    /** The compiler, which a runtime that is not a JDK lacks. */
    JAVAC;

    /** This tool of {@code toolchain}; empty when the toolchain provides none. */
    Optional<Executable> in(Toolchain toolchain) {
        return Optional.ofNullable(toolchain.findTool(executable().value())).map(Executable::new);
    }

    /** The file of this tool in the JDK at {@code home}, named as this operating system names an executable. */
    Path in(Path home) {
        Executable file = Jdk.WINDOWS ? executable().onWindows() : executable();
        return home.resolve("bin").resolve(file.value());
    }

    /** This tool, by the bare name a toolchain and a shell know it by. */
    private Executable executable() {
        return new Executable(Spelling.kebabCase(this).toString());
    }
}
