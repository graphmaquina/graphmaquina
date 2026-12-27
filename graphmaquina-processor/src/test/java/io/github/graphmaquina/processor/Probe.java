package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.ProcessingEnvironment;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.TypeElement;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Lets a test ask one part of the processor directly, inside a javac compilation of plain sources: in each round but
 * the last it hands the environment to the next of the steps the test gives, and no other processor runs.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class Probe extends AbstractProcessor {

    private final Deque<Consumer<ProcessingEnvironment>> steps;

    /**
     * Processes {@code sources}, by the type each declares, without compiling them, and takes one of {@code steps} per
     * round: a step that generates a source is what makes javac run another round. A step no round took is a failure.
     */
    static Compilation.Result process(Map<TypeName, String> sources, List<Consumer<ProcessingEnvironment>> steps) {
        Probe probe = new Probe(new ArrayDeque<>(steps));
        Path project = Compilation.temporaryDirectory();
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager files = compiler.getStandardFileManager(diagnostics, null,
                StandardCharsets.UTF_8)) {
            List<String> options = new ArrayList<>(Compilation.classpathOption(Compilation.classpath()));
            options.addAll(Compilation.outputOption(project));
            options.add(Compilation.ONLY_PROCESSING);
            JavaCompiler.CompilationTask task = compiler.getTask(null, files, diagnostics, options, null,
                    files.getJavaFileObjectsFromPaths(write(project, sources)));
            task.setProcessors(List.of(probe));
            boolean success = task.call();
            if (!probe.steps.isEmpty()) {
                throw new AssertionError("javac ran too few rounds: " + diagnostics.getDiagnostics());
            }
            return new Compilation.Result(success, List.copyOf(diagnostics.getDiagnostics()), project,
                    Probe.class.getClassLoader());
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static List<Path> write(Path project, Map<TypeName, String> sources) throws IOException {
        List<Path> written = new ArrayList<>();
        for (Map.Entry<TypeName, String> source : sources.entrySet()) {
            Path file = Compilation.sourceFile(project.resolve("src"), source.getKey());
            Files.createDirectories(file.getParent());
            written.add(Files.writeString(file, source.getValue(), StandardCharsets.UTF_8));
        }
        return written;
    }

    @Override
    public Set<String> getSupportedAnnotationTypes() {
        return Set.of("*");
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
        if (!round.processingOver() && !steps.isEmpty()) {
            steps.removeFirst().accept(processingEnv);
        }
        return false;
    }
}
