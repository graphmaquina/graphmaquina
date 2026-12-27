package io.github.graphmaquina.runtime;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Runs a class of the tests in a JVM of its own, like this one and with the same class path. */
final class OtherJvm {

    private OtherJvm() { }

    /** Starts {@code main} with {@code options}; what it writes, errors among it, is the output of the process. */
    static Process start(List<String> options, Class<?> main) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.addAll(options);
        command.addAll(List.of(JdkOption.CLASS_PATH.text(), System.getProperty("java.class.path"), main.getName()));
        return new ProcessBuilder(command).redirectErrorStream(true).start();
    }
}
