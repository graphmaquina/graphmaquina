package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.sun.source.util.JavacTask;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.SourceFiles.JavacOption;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

/** What javac says the parameter types of a method are, the oracle of the types this module renders from trees. */
final class JavacParameterTypes {

    private JavacParameterTypes() {
    }

    /**
     * Compiles the same fixture for real and renders the parameter types javac gives {@code type.method} the way
     * the processor renders them before comparing them with a candidate: qualified, with an enclosing type only
     * for an inner class.
     */
    static List<RenderedType> of(List<Path> files, Path classes, TypeName type, MemberName method) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            fileManager.setLocationFromPaths(StandardLocation.CLASS_PATH, SourceFiles.classpath());
            fileManager.setLocationFromPaths(StandardLocation.CLASS_OUTPUT,
                    List.of(Files.createDirectories(classes)));
            JavacTask task = (JavacTask) compiler.getTask(null, fileManager, diagnostics,
                    JavacOption.line(List.of(JavacOption.NO_PROCESSING, JavacOption.release(21))), null,
                    fileManager.getJavaFileObjectsFromPaths(files));
            task.analyze();
            assertEquals(List.of(), diagnostics.getDiagnostics().stream()
                    .filter((Diagnostic<? extends JavaFileObject> diagnostic) ->
                            diagnostic.getKind() == Diagnostic.Kind.ERROR)
                    .map(Object::toString)
                    .toList());
            for (ExecutableElement candidate : ElementFilter.methodsIn(
                    task.getElements().getTypeElement(type.value()).getEnclosedElements())) {
                if (candidate.getSimpleName().contentEquals(method.value())) {
                    List<RenderedType> rendered = new ArrayList<>();
                    for (VariableElement parameter : candidate.getParameters()) {
                        rendered.add(new RenderedType(render(parameter.asType())));
                    }
                    return rendered;
                }
            }
            throw new IllegalStateException("javac found no method " + method + " on " + type);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** The rendering of the processor's {@code ManifestTypes}, for the declared and array types these fixtures use. */
    private static String render(TypeMirror type) {
        if (type instanceof DeclaredType declared) {
            return renderDeclared(declared);
        }
        if (type instanceof ArrayType array) {
            return render(array.getComponentType()) + "[]";
        }
        return type.toString();
    }

    private static String renderDeclared(DeclaredType declared) {
        TypeElement element = (TypeElement) declared.asElement();
        String name = declared.getEnclosingType().getKind() == TypeKind.NONE
                ? element.getQualifiedName().toString()
                : render(declared.getEnclosingType()) + '.' + element.getSimpleName();
        if (declared.getTypeArguments().isEmpty()) {
            return name;
        }
        List<String> arguments = new ArrayList<>();
        for (TypeMirror argument : declared.getTypeArguments()) {
            arguments.add(render(argument));
        }
        return name + '<' + String.join(", ", arguments) + '>';
    }
}
