package io.github.graphmaquina.codegen;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Test support: one operation of {@link CodegenMain#run}, run inside the JVM of the test. Only a test of the exit of
 * the process needs another JVM.
 *
 * @param status the status the operation returned
 * @param output the lines it printed on the output stream
 * @param errors the lines it printed on the error stream
 */
public record CommandLine(int status, List<String> output, List<String> errors) {

    /**
     * The word that says what the tool does, written out as a build plugin passes it, and two words that name no
     * operation, for the tests of what the tool answers to one.
     */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    public enum Operation {

        GENERATE("generate"),
        PREPARE_COMPILE("prepare-compile"),
        COMPLETE_COMPILE("complete-compile"),
        EXPORT_DOT("export-dot"),
        LIST_EXPORTS("list-exports"),
        /** No operation of the tool. */
        COMPILE("compile"),
        /** No operation of the tool, though two of its operations are about exports. */
        EXPORT("export");

        private final String word;

        /** The arguments that ask the tool for this operation over the request file {@code request}. */
        public List<String> over(Path request) {
            return List.of(word, REQUEST_OPTION, request.toString());
        }

        @Override
        public String toString() {
            return word;
        }
    }

    /** The option of the request file. */
    public static final String REQUEST_OPTION = "--request";

    /** Runs {@code operation} over the request file {@code request}, letting through whatever the tool throws. */
    public static CommandLine run(Operation operation, Path request) {
        return run(operation.over(request).toArray(String[]::new));
    }

    /**
     * Runs {@link CodegenMain#run} over {@code arguments}, letting through whatever it throws. They are texts because
     * a user may type anything: a test that types a whole command names its operation instead.
     */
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
