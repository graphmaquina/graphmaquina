package io.github.graphmaquina.gradle;

import lombok.NonNull;
import org.gradle.api.GradleException;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.jvm.toolchain.JavaInstallationMetadata;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.process.ExecOperations;
import org.gradle.process.ExecResult;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Runs one operation of the StateGraph generator as a separate process and writes the request it reads.
 *
 * <p>The generator is never loaded into the plugin's own classloader: it runs under the launcher and over the
 * classpath the generation task of the source set holds — by convention the launcher of the JDK the source set's
 * javac compiles with and the {@code graphmaquinaGenerator} configuration — or the export task, which takes the
 * generation task's by convention, so the build's daemon JVM and the generator's JVM stay independent, and the
 * classes of the application the export draws are loaded in the generator's JVM alone. Its command line is fixed — {@code <operation> --request <file>} — and so is its
 * contract: status {@code 0} means the operation completed, anything else means the build must fail rather than
 * compile against the vocabulary of a previous run. Whatever the generator wrote on its error stream is never
 * dropped: it ends the message of the exception this class throws when the operation failed, and it is a warning
 * of the build log when the operation completed.</p>
 *
 * <p>The request itself is serialized here, by the small encoder below, rather than through the generator's own
 * codec: the plugin depends on the documented JSON shape, not on the {@code graphmaquina-codegen} classes. Strings
 * are written as UTF-8 text with only the escapes JSON requires — a quote, a backslash and every character below
 * {@code U+0020} — so a path carrying spaces, quotes, backslashes or non-ASCII characters round-trips exactly.</p>
 */
final class CodegenProcess {

    /** The generator's entry point; its name is a copy, which {@code graphmaquina-codegen} owns. */
    private static final ClassName MAIN_CLASS = new ClassName("io.github.graphmaquina.codegen.CodegenMain");

    /** The lowest Java feature release the generator and the compilation it prepares are supported on. */
    private static final int MINIMUM_LANGUAGE_VERSION = 21;

    /** Where what a completed operation wrote on its error stream is reported. */
    private static final Logger LOGGER = Logging.getLogger(CodegenProcess.class);

    private final File executable;
    private final List<File> generatorClasspath;
    private final ExecOperations execOperations;

    /**
     * @param executable the {@code java} executable to run the generator with
     * @param generatorClasspath the resolved runtime classpath of {@code graphmaquina-codegen}
     * @param execOperations the service that starts the process
     */
    public CodegenProcess(@NonNull File executable, Iterable<File> generatorClasspath, ExecOperations execOperations) {
        this.executable = executable;
        this.generatorClasspath = List.copyOf(toList(Objects.requireNonNull(generatorClasspath,
            "generatorClasspath")));
        this.execOperations = Objects.requireNonNull(execOperations, "execOperations");
    }

    /**
     * The process for {@code launcher}, refusing a toolchain that cannot run this generator at all.
     *
     * @param launcher the launcher to run the generator under
     * @param generatorClasspath the resolved runtime classpath of {@code graphmaquina-codegen}
     * @param execOperations the service that starts the process
     * @return a process bound to that launcher's executable
     * @throws GradleException if the launcher is below Java 21, or if its installation has no {@code javac} in
     *         {@code bin}, which marks a runtime without {@code jdk.compiler}
     */
    public static CodegenProcess of(@NonNull JavaLauncher launcher, Iterable<File> generatorClasspath,
            ExecOperations execOperations) {
        JavaInstallationMetadata metadata = launcher.getMetadata();
        int languageVersion = metadata.getLanguageVersion().asInt();
        if (languageVersion < MINIMUM_LANGUAGE_VERSION) {
            throw new GradleException("the StateGraph generator needs a Java " + MINIMUM_LANGUAGE_VERSION
                + " toolchain or later, but the one it runs under, the JDK javac compiles with unless the"
                + " generation task's javaLauncher names another, is Java " + languageVersion
                + " at " + metadata.getInstallationPath().getAsFile() + ". Raise java.toolchain.languageVersion,"
                + " the toolchain of the compile task or that javaLauncher, whichever selects it, to "
                + MINIMUM_LANGUAGE_VERSION + " or later.");
        }
        if (!compilerOf(metadata).isFile()) {
            throw new GradleException("the StateGraph generator needs the jdk.compiler module, but the"
                + " installation it runs under, at " + metadata.getInstallationPath().getAsFile()
                + ", carries no " + compilerOf(metadata).getName() + ", so it is a runtime, not a JDK."
                + " Point the generation task's javaLauncher, or whatever selects that installation, at a full JDK "
                + MINIMUM_LANGUAGE_VERSION + " or later.");
        }
        return new CodegenProcess(launcher.getExecutablePath().getAsFile(), generatorClasspath, execOperations);
    }

    /**
     * Runs {@code operation} over {@code requestFile}. What a completed operation wrote on its error stream is
     * logged as a warning.
     *
     * @param operation the operation to run
     * @param requestFile the request the generator reads
     * @throws GradleException if the generator left a nonzero status, carrying what it reported
     */
    public void run(@NonNull GeneratorOperation operation, @NonNull Path requestFile) {
        ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
        ExecResult result = execOperations.javaexec(spec -> {
            spec.setExecutable(executable);
            spec.getMainClass().set(MAIN_CLASS.toString());
            spec.classpath(generatorClasspath);
            // The name of the option is a copy: CodegenMain, in graphmaquina-codegen, owns it.
            spec.args(operation.toString(), "--request", requestFile.toString());
            spec.setErrorOutput(diagnostics);
            spec.setIgnoreExitValue(true);
        });
        String reported = diagnostics.toString(StandardCharsets.UTF_8).strip();
        if (result.getExitValue() != 0) {
            throw new GradleException("the StateGraph generator failed with status " + result.getExitValue()
                + " running '" + operation + "' for " + requestFile
                + (reported.isEmpty() ? "" : System.lineSeparator() + reported));
        }
        if (!reported.isEmpty()) {
            // The operation completed, so this is not a failure; it is still the only place the generator has to
            // report something a build should look at, and a silent error stream loses it.
            LOGGER.warn("the StateGraph generator reported while running '" + operation + "': " + reported);
        }
    }

    /**
     * Writes {@code request} to {@code file} as the flat JSON object the generator reads, creating the
     * directory it belongs to.
     *
     * @param file the request file to write
     * @param request the values of the request
     * @throws UncheckedIOException if the file cannot be written
     */
    public static void write(@NonNull Path file, Request request) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, render(request), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException("cannot write the StateGraph request " + file, failure);
        }
    }

    /**
     * Renders {@code request} as the flat JSON object documented by the generator's manifest codec: the eight
     * members every request carries, then the release and the encoding of the compilation when they are known, in
     * the order the codec lists them.
     *
     * @param request the values of the request
     * @return the JSON document, ending with a newline
     */
    public static String render(@NonNull Request request) {
        StringBuilder json = new StringBuilder(512);
        json.append("{\n");
        path(json, RequestMember.PROJECT_DIRECTORY, request.projectDirectory()).append(",\n");
        paths(json, RequestMember.SOURCES, request.sources()).append(",\n");
        paths(json, RequestMember.CLASSPATH, request.classpath()).append(",\n");
        path(json, RequestMember.SOURCES_OUTPUT, request.sourcesOutput()).append(",\n");
        path(json, RequestMember.PROCESSOR_SOURCES_OUTPUT, request.processorSourcesOutput()).append(",\n");
        path(json, RequestMember.CLASSES_OUTPUT, request.classesOutput()).append(",\n");
        path(json, RequestMember.WORK_DIRECTORY, request.workDirectory()).append(",\n");
        string(member(json, RequestMember.COMPILATION_ID), request.compilationId().toString());
        request.release().ifPresent((Integer release) ->
                member(json.append(",\n"), RequestMember.RELEASE).append(release.intValue()));
        request.encoding().ifPresent((EncodingName encoding) ->
                string(member(json.append(",\n"), RequestMember.ENCODING), encoding.toString()));
        json.append("\n}\n");
        return json.toString();
    }

    /**
     * Writes {@code request} to {@code file} as the flat JSON object the generator's {@code export-dot} operation
     * reads, creating the directory it belongs to.
     *
     * @param file the request file to write
     * @param request the values of the request
     * @throws UncheckedIOException if the file cannot be written
     */
    public static void writeExport(@NonNull Path file, ExportRequest request) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, renderExport(request), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException("cannot write the StateGraph export request " + file, failure);
        }
    }

    /**
     * Renders {@code request} as the flat JSON object documented by the generator's manifest codec: its three
     * members, in the order the codec lists them.
     *
     * @param request the values of the request
     * @return the JSON document, ending with a newline
     */
    public static String renderExport(@NonNull ExportRequest request) {
        StringBuilder json = new StringBuilder(256);
        json.append("{\n");
        path(json, RequestMember.CLASSES_OUTPUT, request.classesOutput()).append(",\n");
        paths(json, RequestMember.CLASSPATH, request.classpath()).append(",\n");
        path(json, RequestMember.OUTPUT_DIRECTORY, request.outputDirectory());
        json.append("\n}\n");
        return json.toString();
    }

    /**
     * Writes the request of the generator's {@code list-exports} operation to {@code file}, creating the directory it
     * belongs to: the flat JSON object whose one member, {@code classpath}, lists the entries whose export indexes the
     * operation reports.
     *
     * @param file the request file to write
     * @param classpath the classpath entries, each an absolute path
     * @throws UncheckedIOException if the file cannot be written
     */
    public static void writeListExports(@NonNull Path file, List<File> classpath) {
        StringBuilder json = new StringBuilder(256);
        json.append("{\n");
        paths(json, RequestMember.CLASSPATH, List.copyOf(Objects.requireNonNull(classpath, "classpath")));
        json.append("\n}\n");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException("cannot write the StateGraph list-exports request " + file, failure);
        }
    }

    /** Appends the name of {@code member}, up to where its value starts. */
    private static StringBuilder member(StringBuilder json, RequestMember member) {
        json.append("  ");
        return string(json, member.toString()).append(": ");
    }

    private static StringBuilder path(StringBuilder json, RequestMember member, File file) {
        return string(member(json, member), file.getPath());
    }

    private static StringBuilder paths(StringBuilder json, RequestMember member, List<File> files) {
        member(json, member).append("[");
        for (int index = 0; index < files.size(); index++) {
            json.append(index == 0 ? "\n    " : ",\n    ");
            string(json, files.get(index).getPath());
        }
        return json.append(files.isEmpty() ? "]" : "\n  ]");
    }

    /**
     * Appends {@code text} as a JSON string. Only what JSON forbids unescaped is escaped: the quote, the
     * backslash and every character below {@code U+0020}; everything else, non-ASCII included, is written as
     * itself and carried by the UTF-8 encoding of the file.
     */
    private static StringBuilder string(StringBuilder json, String text) {
        json.append('"');
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            switch (character) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\b' -> json.append("\\b");
                case '\f' -> json.append("\\f");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> {
                    if (character < 0x20) {
                        json.append(String.format("\\u%04x", (int) character));
                    } else {
                        json.append(character);
                    }
                }
            }
        }
        return json.append('"');
    }

    /** The compiler executable of {@code metadata}'s installation, whose absence means a runtime, not a JDK. */
    private static File compilerOf(JavaInstallationMetadata metadata) {
        return JdkTool.JAVAC.in(metadata.getInstallationPath()).getAsFile();
    }

    private static List<File> toList(Iterable<File> files) {
        List<File> entries = new ArrayList<>();
        for (File file : files) {
            entries.add(file);
        }
        return entries;
    }

    /**
     * The values of one export request, as the generator's flat JSON object carries them. Every file is an absolute
     * execution path, written exactly as the build resolved it: a {@link File} keeps that text, which a {@link Path}
     * may normalize or refuse.
     *
     * @param classesOutput where javac wrote the classes of the source set, its published index among them
     * @param classpath the runtime classpath of the source set, its class output and {@code graphmaquina-core} included
     * @param outputDirectory where the diagrams are written
     */
    public record ExportRequest(@NonNull File classesOutput, List<File> classpath, @NonNull File outputDirectory) {

        /** Copies the classpath, so a request never reflects a later change of the collection it was built from. */
        public ExportRequest {
            classpath = List.copyOf(Objects.requireNonNull(classpath, "classpath"));
        }
    }

    /**
     * The values of one generation request, as the generator's flat JSON object carries them. Every file is an
     * absolute execution path, written exactly as the build resolved it, as in an {@link ExportRequest}.
     *
     * @param projectDirectory the directory the compilation belongs to
     * @param sources the original sources, as source roots or, for a root the build filters, as the files
     *         it selects; none of them overlaps an output directory
     * @param classpath the compile classpath the generator resolves headers and published indexes against
     * @param sourcesOutput where the generated vocabulary is written
     * @param processorSourcesOutput where the annotation processor writes its own sources
     * @param classesOutput where javac writes the classes of this compilation
     * @param workDirectory where the manifests and the inventories of this compilation live
     * @param compilationId the identity of the project and source set, by default {@code group:name:sourceSet},
     *         or {@code name:sourceSet} when the project's group is empty
     * @param release the Java release javac compiles the source set at, or nothing when it is not known, which the
     *         generator reads as release 21
     * @param encoding the name of the charset javac reads the sources in, or nothing when the compilation names
     *         none, which the generator reads as UTF-8
     */
    public record Request(@NonNull File projectDirectory, List<File> sources, List<File> classpath,
            File sourcesOutput, File processorSourcesOutput, File classesOutput, File workDirectory,
            CompilationId compilationId, @NonNull Optional<Integer> release,
            @NonNull Optional<EncodingName> encoding) {

        /** Copies the two lists, so a request never reflects a later change of the collection it was built from. */
        public Request {
            sources = List.copyOf(Objects.requireNonNull(sources, "sources"));
            classpath = List.copyOf(Objects.requireNonNull(classpath, "classpath"));
            Objects.requireNonNull(sourcesOutput, "sourcesOutput");
            Objects.requireNonNull(processorSourcesOutput, "processorSourcesOutput");
            Objects.requireNonNull(classesOutput, "classesOutput");
            Objects.requireNonNull(workDirectory, "workDirectory");
            Objects.requireNonNull(compilationId, "compilationId");
        }

        /**
         * A request that names neither the release nor the encoding of the compilation.
         *
         * @param projectDirectory the directory the compilation belongs to
         * @param sources the original sources
         * @param classpath the compile classpath
         * @param sourcesOutput where the generated vocabulary is written
         * @param processorSourcesOutput where the annotation processor writes its own sources
         * @param classesOutput where javac writes the classes of this compilation
         * @param workDirectory where the manifests and the inventories of this compilation live
         * @param compilationId the identity of the project and source set
         */
        public Request(File projectDirectory, List<File> sources, List<File> classpath,
                File sourcesOutput, File processorSourcesOutput, File classesOutput, File workDirectory,
                CompilationId compilationId) {
            this(projectDirectory, sources, classpath, sourcesOutput, processorSourcesOutput, classesOutput,
                    workDirectory, compilationId, Optional.empty(), Optional.empty());
        }
    }
}
