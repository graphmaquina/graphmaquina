package io.github.graphmaquina.codegen.source;

import io.github.graphmaquina.codegen.name.TypeName;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

/**
 * Test support for the tests of the generator: materializes source texts on disk, exposes the classpath of the
 * test JVM, compiles a fixture into a jar so binary headers are exercised for real, and compiles original plus
 * generated sources under the project's own strict compiler options.
 */
public final class SourceFiles {

    /** What the name of a source file ends with. */
    public static final String SUFFIX = ".java";
    /** What the name of a class file ends with. */
    public static final String CLASS_SUFFIX = ".class";

    private SourceFiles() {
    }

    /**
     * Writes each entry under {@code directory} at the package path its qualified type name implies and returns
     * the written paths, ordered by qualified name so a test never depends on map iteration order.
     */
    public static List<Path> write(Path directory, Map<TypeName, String> sources) {
        List<TypeName> names = new ArrayList<>(sources.keySet());
        names.sort(TypeName::compareTo);
        List<Path> written = new ArrayList<>();
        for (TypeName name : names) {
            Path file = source(directory, name);
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, sources.get(name), StandardCharsets.UTF_8);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            written.add(file);
        }
        return List.copyOf(written);
    }

    /** The file below {@code root} that a source named after {@code type}, a top-level type, stands in. */
    public static Path source(Path root, TypeName type) {
        return root.resolve(type.value().replace('.', '/') + SUFFIX);
    }

    /** The file below {@code root} that javac writes {@code type}, a top-level type, to. */
    public static Path classFile(Path root, TypeName type) {
        return root.resolve(type.value().replace('.', '/') + CLASS_SUFFIX);
    }

    /** The jar named {@code name}, without its extension, in {@code directory}. */
    public static Path jarFile(Path directory, String name) {
        return directory.resolve(name + ".jar");
    }

    /** The classpath of the test JVM as its own option spells it, for a JVM or a javac that takes text. */
    public static String classpathText() {
        return System.getProperty("java.class.path");
    }

    /** The classpath of the test JVM, which carries the StateGraph markers and {@code Machine} as binaries. */
    public static List<Path> classpath() {
        List<Path> entries = new ArrayList<>();
        for (String entry : classpathText().split(File.pathSeparator)) {
            if (!entry.isEmpty()) {
                entries.add(Path.of(entry));
            }
        }
        return List.copyOf(entries);
    }

    /**
     * Compiles {@code sources} with {@code -proc:none --release 21} and packs the result into {@code jar}. The
     * sources stay in {@code jar-sources} and the classes in {@code jar-classes}, both under {@code workDirectory}.
     */
    public static Path compileToJar(Path workDirectory, Map<TypeName, String> sources, Path jar) {
        try {
            Path sourceRoot = Files.createDirectories(workDirectory.resolve("jar-sources"));
            Path classes = Files.createDirectories(jarClasses(workDirectory));
            compile(write(sourceRoot, sources), classes);
            pack(classes, jar);
            return jar;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** The same, into a jar of {@code workDirectory} whose name tells a test nothing. */
    public static Path compileToJar(Path workDirectory, Map<TypeName, String> sources) {
        return compileToJar(workDirectory, sources, workDirectory.resolve("base.jar"));
    }

    /** Where {@link #compileToJar} leaves the classes it packs. */
    public static Path jarClasses(Path workDirectory) {
        return workDirectory.resolve("jar-classes");
    }

    /**
     * Compiles {@code files} against the test classpath with {@code -proc:none --release 21} and the options every
     * module of this project compiles with, {@code -Xlint:all,-serial -Werror}, and returns what javac reported.
     */
    public static Compilation compileStrict(List<Path> files, Path classes) {
        return compileStrict(files, classes, List.of());
    }

    /**
     * The same, with {@code extra} appended, so a test can compile a fixture under a debug setting of its own,
     * for example {@code -g:none}, which drops the attributes a class output is normally read back through.
     */
    public static Compilation compileStrict(List<Path> files, Path classes, List<JavacOption> extra) {
        return compileStrict(files, classes, extra, StandardCharsets.UTF_8);
    }

    /**
     * The same, reading every source in {@code encoding}, as javac reads the sources of a project that declares
     * that encoding. The encoding is the file manager's own: javac lets it win over an {@code -encoding} option.
     */
    public static Compilation compileStrict(List<Path> files, Path classes, Charset encoding) {
        return compileStrict(files, classes, List.of(), encoding);
    }

    private static Compilation compileStrict(List<Path> files, Path classes, List<JavacOption> extra,
            Charset encoding) {
        try {
            Files.createDirectories(classes);
            List<JavacOption> options = new ArrayList<>(List.of(JavacOption.NO_PROCESSING,
                    new JavacOption("-Xlint:all,-serial"), new JavacOption("-Werror"), JavacOption.release(21)));
            options.addAll(extra);
            return run(files, classes, options, encoding);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static void compile(List<Path> files, Path classes) throws IOException {
        Compilation compilation = run(files, classes,
                List.of(JavacOption.NO_PROCESSING, JavacOption.release(21)), StandardCharsets.UTF_8);
        if (!compilation.success()) {
            throw new IllegalStateException("fixture compilation failed: " + compilation.diagnostics());
        }
    }

    private static Compilation run(List<Path> files, Path classes, List<JavacOption> options, Charset encoding)
            throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(diagnostics, Locale.ROOT, encoding)) {
            fileManager.setLocationFromPaths(StandardLocation.CLASS_PATH, classpath());
            fileManager.setLocationFromPaths(StandardLocation.CLASS_OUTPUT, List.of(classes));
            JavaCompiler.CompilationTask task = compiler.getTask(null, fileManager, diagnostics,
                    JavacOption.line(options), null,
                    fileManager.getJavaFileObjectsFromPaths(files));
            boolean called = Boolean.TRUE.equals(task.call());
            List<Diagnostic<? extends JavaFileObject>> reported = List.copyOf(diagnostics.getDiagnostics());
            boolean success = called && reported.stream().noneMatch(
                    (Diagnostic<? extends JavaFileObject> diagnostic) -> diagnostic.getKind() == Diagnostic.Kind.ERROR);
            return new Compilation(success, reported);
        }
    }

    /**
     * What one compilation reported: whether it succeeded, which takes javac's task returning {@code true} and no
     * diagnostic of kind {@code ERROR}, since javac reports some errors without failing its task, such as a byte the
     * encoding cannot decode in a comment; and every diagnostic it produced, in order.
     */
    public record Compilation(boolean success, List<Diagnostic<? extends JavaFileObject>> diagnostics) {

        /** The javac codes of the diagnostics, for assertions that must not depend on a localized message. */
        public List<JavacCode> codes() {
            return diagnostics.stream().map(Diagnostic::getCode).map(JavacCode::new).toList();
        }

        /** The diagnostics rendered in the root locale, for a failure message a developer can read. */
        public List<String> messages() {
            return diagnostics.stream().map(diagnostic -> diagnostic.getMessage(Locale.ROOT)).toList();
        }
    }

    /** The code of a diagnostic of javac, which, unlike its message, no locale changes. */
    public record JavacCode(String value) {

        /** An expression, such as the element of an annotation, of a type its place does not take. */
        public static final JavacCode INCOMPATIBLE_TYPES = new JavacCode("compiler.err.prob.found.req");
        /** An annotation where its type does not let it be written. */
        public static final JavacCode ANNOTATION_NOT_APPLICABLE =
                new JavacCode("compiler.err.annotation.type.not.applicable");
        /** A byte that the encoding of the source cannot decode. */
        public static final JavacCode UNDECODABLE_BYTE = new JavacCode("compiler.err.illegal.char.for.encoding");

        /** Whether the diagnostic is an error, and no warning. */
        public boolean isError() {
            return value.startsWith("compiler.err.");
        }

        @Override
        public String toString() {
            return value;
        }
    }

    /** An option of javac, with its argument when it takes one, as the words of a command line spell it. */
    public record JavacOption(List<String> words) {

        /** Runs no annotation processor, though the class path of the test JVM may carry one. */
        public static final JavacOption NO_PROCESSING = new JavacOption("-proc:none");
        /** Lets a source name a class that another file declares beside the class it is named after. */
        public static final JavacOption NO_AUXILIARY_CLASS_LINT = new JavacOption("-Xlint:-auxiliaryclass");

        /** The option {@code word}, which takes no argument. */
        public JavacOption(String word) {
            this(List.of(word));
        }

        /** Compiles for the release {@code release} of Java. */
        public static JavacOption release(int release) {
            return new JavacOption(List.of("--release", String.valueOf(release)));
        }

        /** Reads classes from the class path of the test JVM and then from {@code entry}. */
        public static JavacOption classpathWith(Path entry) {
            return new JavacOption(List.of("-classpath", classpathText() + File.pathSeparator + entry));
        }

        /** The words of {@code options}, in order, which is how a task of javac takes them. */
        public static List<String> line(List<JavacOption> options) {
            return options.stream().map(JavacOption::words).flatMap(List::stream).toList();
        }
    }

    private static void pack(Path classes, Path jar) throws IOException {
        Files.createDirectories(jar.getParent());
        try (OutputStream target = Files.newOutputStream(jar);
                JarOutputStream out = new JarOutputStream(target)) {
            List<Path> entries;
            try (Stream<Path> walk = Files.walk(classes)) {
                entries = walk.filter(Files::isRegularFile).sorted().toList();
            }
            for (Path entry : entries) {
                out.putNextEntry(new JarEntry(classes.relativize(entry).toString().replace(File.separatorChar, '/')));
                out.write(Files.readAllBytes(entry));
                out.closeEntry();
            }
        }
    }
}
