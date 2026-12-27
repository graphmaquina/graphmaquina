package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Definition;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import org.junit.jupiter.api.Test;

/** How the values of an annotation are read by the names of its elements. */
class AnnotationsTest {

    private static final TypeName MARKED = new TypeName("fx.Marked");

    /** Asking for an element the annotation does not have is a mistake of the caller, which the failure names. */
    @Test
    void anElementTheAnnotationDoesNotHaveIsRefusedByName() {
        List<String> refusals = new ArrayList<>();

        Compilation.Result result = Probe.process(Map.of(MARKED,
                "package fx;\n@SuppressWarnings(\"unused\")\npublic final class Marked { }\n"),
                List.of((ProcessingEnvironment environment) -> {
                    AnnotationMirror annotation = environment.getElementUtils().getTypeElement(MARKED.value())
                            .getAnnotationMirrors().get(0);
                    Annotations annotations = new Annotations(environment.getElementUtils());
                    refusals.add(assertThrows(IllegalArgumentException.class,
                            () -> annotations.<Definition>values(annotation).value(Definition.TERMINALS)).getMessage());
                }));

        assertEquals(List.of("java.lang.SuppressWarnings has no element terminals"), refusals, result.describe());
    }
}
