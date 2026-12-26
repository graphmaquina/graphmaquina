package io.github.graphmaquina.gradle;

import lombok.RequiredArgsConstructor;
import org.gradle.api.file.Directory;
import org.gradle.api.file.RegularFile;

import java.util.Locale;

/** The executables of a JDK that the plugin looks for in an installation. */
@RequiredArgsConstructor
enum JdkTool {

    /** The launcher of the JVM. */
    JAVA("java"),

    /** The compiler, whose absence means a runtime, not a JDK. */
    JAVAC("javac");

    private final String spelling;

    /** This executable of {@code installation}: {@code bin/<tool>}, or {@code bin/<tool>.exe} on Windows. */
    RegularFile in(Directory installation) {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        return installation.file("bin/" + spelling + (windows ? ".exe" : ""));
    }
}
