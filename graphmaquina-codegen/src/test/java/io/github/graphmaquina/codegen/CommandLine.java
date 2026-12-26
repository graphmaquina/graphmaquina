package io.github.graphmaquina.codegen;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Test support: one operation of {@link CodegenMain#run}, run inside the JVM of the test. Only a test of the exit of
 * the process needs another JVM.
 *
 * @param status the status the operation returned
 * @param output the lines it printed on the output stream
 * @param errors the lines it printed on the error stream
 */
public record CommandLine(int status, List<String> output, List<String> errors) {

    /** Runs {@link CodegenMain#run} over {@code arguments}, letting through whatever it throws. */
    public static CommandLine run(String... arguments) {
        PrintStream out = System.out;
        PrintStream err = System.err;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(output, true, StandardCharsets.UTF_8));
            System.setErr(new PrintStream(errors, true, StandardCharsets.UTF_8));
            int status = CodegenMain.run(arguments);
            return new CommandLine(status, lines(output), lines(errors));
        } finally {
            System.setOut(out);
            System.setErr(err);
        }
    }

    private static List<String> lines(ByteArrayOutputStream printed) {
        return printed.toString(StandardCharsets.UTF_8).lines().toList();
    }
}
