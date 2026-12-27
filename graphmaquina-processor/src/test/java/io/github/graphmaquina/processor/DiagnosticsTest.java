package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Container;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.TypeElement;
import org.junit.jupiter.api.Test;

/** What the processor learns from its diagnostics: how many errors it reported, and where a value is written. */
class DiagnosticsTest {

    private static final TypeName MARKED_NAME = new TypeName("fx.Marked");

    private static final Map<TypeName, String> MARKED = Map.of(MARKED_NAME,
            "package fx;\n@SuppressWarnings(\"unused\")\npublic final class Marked { }\n");

    /** What a check reads to know whether anything was reported counts every error, anchored or not. */
    @Test
    void anErrorOfTheCompilationItselfCountsLikeOneOfADeclaration() {
        List<Integer> counted = new ArrayList<>();

        Compilation.Result result = Probe.process(MARKED, List.of((ProcessingEnvironment environment) -> {
            Diagnostics diagnostics = new Diagnostics(environment);
            counted.add(diagnostics.errors());
            diagnostics.error(DiagnosticCode.SG599, "of the compilation");
            counted.add(diagnostics.errors());
            diagnostics.error(DiagnosticCode.SG604, "of a declaration", marked(environment));
            counted.add(diagnostics.errors());
        }));

        assertEquals(List.of(0, 1, 2), counted, result.describe());
        assertEquals(List.of("ERROR -:-1:-1 [" + DiagnosticCode.SG599 + "] of the compilation",
                "ERROR Marked.java:3:14 [" + DiagnosticCode.SG604 + "] of a declaration"), result.located());
    }

    /** Only an anchor that names a value written in the source has a place there to order occurrences by. */
    @Test
    void onlyAnAnchorThatNamesAWrittenValueHasASourceStart() {
        List<OptionalLong> starts = new ArrayList<>();

        Compilation.Result result = Probe.process(MARKED, List.of((ProcessingEnvironment environment) -> {
            Diagnostics diagnostics = new Diagnostics(environment);
            TypeElement type = marked(environment);
            AnnotationMirror annotation = type.getAnnotationMirrors().get(0);
            starts.add(diagnostics.sourceStart(DiagnosticAnchor.of(type)));
            starts.add(diagnostics.sourceStart(DiagnosticAnchor.of(type, annotation)));
            starts.add(diagnostics.sourceStart(DiagnosticAnchor.of(type, annotation,
                    new Annotations(environment.getElementUtils()).<Container>values(annotation)
                            .value(Container.VALUE))));
        }));

        assertEquals(List.of(OptionalLong.empty(), OptionalLong.empty(),
                OptionalLong.of(MARKED.get(MARKED_NAME).indexOf("\"unused\""))), starts, result.describe());
    }

    private static TypeElement marked(ProcessingEnvironment environment) {
        return environment.getElementUtils().getTypeElement(MARKED_NAME.value());
    }
}
