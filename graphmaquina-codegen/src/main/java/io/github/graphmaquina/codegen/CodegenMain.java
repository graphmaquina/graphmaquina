package io.github.graphmaquina.codegen;

import io.github.graphmaquina.codegen.export.DotExport;
import io.github.graphmaquina.codegen.export.ExportIndexReport;
import io.github.graphmaquina.codegen.internal.Origins;
import io.github.graphmaquina.codegen.manifest.ManifestCodec;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.output.CompilationOutputs;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The command line the Gradle and Maven plugins drive the generator with: one operation and one request file
 * per invocation, nothing else.
 *
 * <pre>{@code
 * io.github.graphmaquina.codegen.CodegenMain generate --request request.json
 * io.github.graphmaquina.codegen.CodegenMain prepare-compile --request request.json
 * io.github.graphmaquina.codegen.CodegenMain complete-compile --request request.json
 * io.github.graphmaquina.codegen.CodegenMain export-dot --request export-request.json
 * io.github.graphmaquina.codegen.CodegenMain list-exports --request list-exports-request.json
 * }</pre>
 *
 * <p>{@code generate} emits the typed vocabulary and the manifest before javac; {@code prepare-compile} retires
 * the outputs of the previous cycle and invalidates the published index, also before javac;
 * {@code complete-compile} runs only after javac succeeded and publishes what it produced. A build never runs
 * the last one after a failed compilation. {@code export-dot} reads another request, an
 * {@link ExportRequest}, and writes the Graphviz DOT of every machine a completed compilation published, as
 * {@link DotExport} describes, printing the absolute path of each file it wrote on the output stream, one per line,
 * in the order of the index. {@code list-exports} reads an {@link ExportListRequest} and prints, on the output stream,
 * the report of the export indexes its classpath carries, as {@link ExportIndexReport} describes; an index the report
 * marks as refused does not fail the operation.</p>
 *
 * <p>Nothing is caught and continued. An operation this tool cannot run leaves status {@code 1} and a message on
 * the error stream naming the operation, the request file and the cause, with its SG code when it has one and
 * the original source location the diagnostic is anchored to when it has one; only a {@link VirtualMachineError}
 * other than a {@link StackOverflowError} is left to the JVM, which reports it its own way and also exits with
 * status {@code 1}. Arguments this tool does not accept leave status {@code 2}. A build that ignored either status
 * would compile against the vocabulary of a previous run, so the status is the whole contract.</p>
 */
public final class CodegenMain {

    private static final int FAILED = 1;
    private static final int MISUSED = 2;

    /** The options of the command line, each printed as it is written there. */
    private enum Option {
        REQUEST;

        @Override
        public String toString() {
            return "--" + name().toLowerCase(Locale.ROOT);
        }
    }

    private CodegenMain() {
    }

    /** Runs {@link #run(String[])} and leaves its status to the build that started this process. */
    public static void main(String[] arguments) {
        System.exit(run(arguments));
    }

    /**
     * Runs one operation over one request file and returns the status a build must act on: {@code 0} when the
     * operation completed, {@code 1} when it failed, {@code 2} when the arguments are not the ones this tool
     * accepts.
     *
     * <p>A failure is reported, never thrown: an exception or an {@link Error} the operation raises, such as a
     * {@link StackOverflowError} or the {@link LinkageError} of a runtime without {@code jdk.compiler}, is printed
     * as one report, on one line unless a message it quotes breaks lines as some javac diagnostics do, and returns
     * {@code 1}. Only a {@link VirtualMachineError} other than a {@link StackOverflowError}, such as an
     * {@link OutOfMemoryError}, after which the JVM cannot be trusted to report anything, propagates, and ends the
     * process with status {@code 1} all the same.</p>
     */
    public static int run(String[] arguments) {
        if (arguments.length != 3) {
            return misused("expected one operation and " + Option.REQUEST + " <file>, got "
                + arguments.length + " argument(s): " + String.join(" ", arguments));
        }
        Optional<Operation> operation = Operation.of(arguments[0]);
        if (operation.isEmpty()) {
            return misused("unknown operation '" + arguments[0] + "'; expected one of " + operations(", "));
        }
        if (!Option.REQUEST.toString().equals(arguments[1])) {
            return misused(operation.get() + ": expected " + Option.REQUEST + " as the second argument, got '"
                + arguments[1] + "'");
        }
        String problem = operation.get() + " failed for " + arguments[2];
        try {
            perform(operation.get(), Path.of(arguments[2]));
            return 0;
        } catch (IOException | RuntimeException failure) {
            return failed(problem, failure);
        } catch (Error failure) {
            // An exhausted heap or a broken JVM cannot be trusted to print anything; uncaught, it still exits 1.
            if (failure instanceof VirtualMachineError && !(failure instanceof StackOverflowError)) {
                throw failure;
            }
            return failed(problem, failure);
        }
    }

    /**
     * Runs {@code operation} over the request in {@code requestFile}, printing the files
     * {@code export-dot} wrote and the report {@code list-exports} composed on the output stream, one per line.
     */
    private static void perform(Operation operation, Path requestFile) throws IOException {
        switch (operation) {
            case EXPORT_DOT -> print(DotExport.export(ManifestCodec.readExportRequest(requestFile)));
            case LIST_EXPORTS -> print(ExportIndexReport.lines(
                    ManifestCodec.readExportListRequest(requestFile).classpath()));
            case GENERATE -> StateGraphCodegen.generate(ManifestCodec.readRequest(requestFile));
            case PREPARE_COMPILE -> CompilationOutputs.prepare(ManifestCodec.readRequest(requestFile));
            case COMPLETE_COMPILE -> CompilationOutputs.complete(ManifestCodec.readRequest(requestFile));
        }
    }

    /** The name of every operation, with {@code separator} between two of them. */
    private static String operations(String separator) {
        return Arrays.stream(Operation.values()).map(Operation::toString).collect(Collectors.joining(separator));
    }

    /** Prints each of {@code lines} on the output stream, one per line, in order. */
    private static void print(Iterable<?> lines) {
        for (Object line : lines) {
            System.out.println(line);
        }
    }

    /** Reports {@code problem}, an operation that could not run, and returns the status that says exactly that. */
    private static int failed(String problem, Throwable failure) {
        report(problem + ": " + describe(failure));
        return FAILED;
    }

    /**
     * The failure as a build should read it: the SG code when the generator assigned one, with the original source
     * location the diagnostic is anchored to when it has one, followed by every cause underneath it, since the
     * outermost message alone usually says what the tool was doing and not what went wrong.
     */
    static String describe(Throwable failure) {
        StringBuilder description = new StringBuilder(headline(failure));
        java.util.Set<Throwable> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        seen.add(failure);
        for (Throwable cause = failure.getCause(); cause != null && seen.add(cause); cause = cause.getCause()) {
            description.append(": ").append(headline(cause));
        }
        return description.toString();
    }

    /**
     * One link of the chain: the SG code in brackets and the message when the generator assigned a code, followed by
     * {@code (at path:line:column)} when the diagnostic is anchored to an original source; the type and the message
     * otherwise.
     */
    private static String headline(Throwable failure) {
        if (failure instanceof CodegenException diagnosed) {
            return "[" + diagnosed.code() + "] " + diagnosed.getMessage() + diagnosed.location()
                .map((SourceLocation anchor) ->
                        " (at " + Origins.describe(anchor) + ':' + anchor.column() + ')')
                .orElse("");
        }
        return failure.getClass().getName() + ": " + failure.getMessage();
    }

    /** Reports arguments this tool does not accept and returns the status that says exactly that. */
    private static int misused(String problem) {
        report(problem);
        System.err.println("usage: " + CodegenMain.class.getName() + " <" + operations("|") + "> " + Option.REQUEST
            + " <file>");
        return MISUSED;
    }

    /** Prints {@code problem} on the error stream, as this tool's. */
    private static void report(String problem) {
        System.err.println("graphmaquina: " + problem);
    }
}
