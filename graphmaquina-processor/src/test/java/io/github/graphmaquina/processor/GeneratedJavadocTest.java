package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.name.TransitionName;
import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.DocumentationTool;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The generated sources document every member a {@code javadoc} run documents: the author cannot add a comment to a
 * generated file, so a documentation build that fails on warnings, under the default doclint or
 * {@code -Xdoclint:all}, must not find one there. Only the generated sources are documented; the author's own
 * sources, compiled already, are on the classpath, so their warnings are theirs and are not counted.
 */
class GeneratedJavadocTest {

    /** What the run checks of the comments, by the options that ask for it. */
    @RequiredArgsConstructor
    private enum Doclint {

        DEFAULT(List.of()),
        ALL(List.of("-Xdoclint:all"));

        private final List<String> options;
    }

    @ParameterizedTest
    @EnumSource
    void aMachineItsPairAndItsSetDocumentEveryMemberTheyDeclare(Doclint doclint) {
        Map<TypeName, String> sources = Fixtures.withLibrary(Fixtures.DOCS_HEADER.with(Fixtures.DOCS_WATCH),
                Fixtures.DOCS_BODY, Fixtures.LIBRARY);

        assertEquals("", javadoc(sources, doclint));
    }

    @ParameterizedTest
    @EnumSource
    void parentsTheirChildrenAndTheirSetDocumentEveryMemberTheyDeclare(Doclint doclint) {
        assertEquals("", javadoc(SubmachineGenerationTest.billing(), doclint));
    }

    @ParameterizedTest
    @EnumSource
    void aMachineWithChecksDocumentsTheMethodsThatImplementThem(Doclint doclint) {
        Map<TypeName, String> sources = TypedCheckGenerationTest.withCheck(
                RenderedType.of(FxTypes.VERDICT));

        assertEquals("", javadoc(sources, doclint));
    }

    @ParameterizedTest
    @EnumSource
    void aMachineWithChoicesDocumentsTheMethodsThatImplementThem(Doclint doclint) {
        TransitionName[] candidates = {TypedChoiceGenerationTest.REJECT, TypedChoiceGenerationTest.APPROVE};
        Map<TypeName, String> sources = TypedChoiceGenerationTest.choosing(
                TypedChoiceGenerationTest.choice(TypedChoiceGenerationTest.Answer.OUTCOME,
                        TypedChoiceGenerationTest.REVIEW_WITH_A_VERDICT, candidates)
                + TypedChoiceGenerationTest.choice(TypedChoiceGenerationTest.Answer.ELIGIBILITY,
                        TypedChoiceGenerationTest.CAN_REVIEW, candidates));

        assertEquals("", javadoc(sources, doclint));
    }

    /**
     * Compiles {@code sources} as a consumer build does, then runs {@code javadoc} over the generated sources alone
     * with the options of {@code doclint}, and answers every warning and error it reports, one per line.
     */
    private static String javadoc(Map<TypeName, String> sources, Doclint doclint) {
        Compilation.Prepared prepared = Compilation.prepare(sources);
        Compilation.Result compiled = Compilation.compilePrepared(prepared);
        assertTrue(compiled.success(), compiled.describe());
        GenerationRequest request = prepared.request();
        List<Path> generated = new ArrayList<>(Compilation.javaFiles(request.sourcesOutput()));
        generated.addAll(Compilation.javaFiles(request.processorSourcesOutput()));
        assertTrue(generated.size() > 1, generated.toString());
        DocumentationTool tool = ToolProvider.getSystemDocumentationTool();
        DiagnosticCollector<JavaFileObject> collector = new DiagnosticCollector<>();
        StringWriter output = new StringWriter();
        try (StandardJavaFileManager manager = tool.getStandardFileManager(collector, null, request.encoding())) {
            List<String> options = options(request, doclint);
            boolean success = Boolean.TRUE.equals(tool.getTask(output, manager, collector, null, options,
                    manager.getJavaFileObjectsFromPaths(generated)).call());
            StringBuilder reported = reported(collector);
            assertTrue(success || reported.length() > 0, output.toString());
            return reported.toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The classpath the consumer compiled with, and the classes it produced. */
    private static List<Path> classpath(GenerationRequest request) {
        List<Path> classpath = new ArrayList<>(request.classpath());
        classpath.add(request.classesOutput());
        return classpath;
    }

    private static List<String> options(GenerationRequest request, Doclint doclint) {
        List<String> options = new ArrayList<>(Compilation.classpathOption(classpath(request)));
        options.addAll(Compilation.outputOption(Compilation.temporaryDirectory()));
        options.addAll(Compilation.encodingOption(request.encoding()));
        options.addAll(List.of("-quiet", "-Xmaxwarns", "10000"));
        options.addAll(doclint.options);
        return options;
    }

    /** Every warning and error the run reported, one per line; notes are left out. */
    private static StringBuilder reported(DiagnosticCollector<JavaFileObject> collector) {
        StringBuilder reported = new StringBuilder();
        for (Diagnostic<? extends JavaFileObject> diagnostic : collector.getDiagnostics()) {
            if (diagnostic.getKind() != Diagnostic.Kind.NOTE) {
                reported.append(diagnostic.getKind()).append(' ')
                        .append(diagnostic.getSource() == null ? "" : diagnostic.getSource().getName())
                        .append(':').append(diagnostic.getLineNumber()).append(": ")
                        .append(diagnostic.getMessage(null)).append('\n');
            }
        }
        return reported;
    }
}
