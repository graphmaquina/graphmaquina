package consumer;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/** The JDK's compiler, as the tests run it over a source that a consumer or a guide would write. */
final class Javac {

    /** Java 21 without annotation processors, where every warning fails except those about serialization. */
    private static final List<String> STRICT =
            List.of("--release", "21", "-proc:none", "-Xlint:all,-serial", "-Werror");

    private Javac() { }

    /** What a compilation left: the directory of its classes, whether it succeeded, and what javac reported. */
    record Compilation(Path classes, boolean succeeded, List<Diagnostic<? extends JavaFileObject>> diagnostics) {

        /** Returns a line for each diagnostic, or a single one that says so when it failed without any. */
        List<String> report() {
            if (diagnostics.isEmpty() && !succeeded) {
                return List.of("javac produced no classes and no diagnostic");
            }
            return diagnostics.stream()
                    .map((Diagnostic<? extends JavaFileObject> diagnostic) -> diagnostic.getKind() + " at line "
                            + diagnostic.getLineNumber() + ": " + diagnostic.getMessage(null))
                    .toList();
        }
    }

    /** Compiles the file {@code source} against {@code classPath} alone, into a directory beside that file. */
    static Compilation compile(Path source, ClassPath classPath) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "this test needs a JDK compiler, not a JRE");
        Path classes = Files.createDirectories(source.resolveSibling("classes"));
        List<String> options = new ArrayList<>(STRICT);
        options.addAll(classPath.option());
        options.addAll(List.of("-d", classes.toString()));
        DiagnosticCollector<JavaFileObject> collector = new DiagnosticCollector<>();
        try (StandardJavaFileManager manager = compiler.getStandardFileManager(collector, null, UTF_8)) {
            Iterable<? extends JavaFileObject> units = manager.getJavaFileObjectsFromPaths(List.of(source));
            boolean succeeded = compiler.getTask(null, manager, collector, options, null, units).call();
            return new Compilation(classes, succeeded, collector.getDiagnostics());
        }
    }
}
