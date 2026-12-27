package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.internal.GeneratedVocabulary;
import io.github.graphmaquina.annotation.internal.VocabularyKind;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.ArrayList;
import java.util.List;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import lombok.RequiredArgsConstructor;

/** Finds the declarations of a machine that belong to its own vocabulary, and refuses those of another one. */
@RequiredArgsConstructor
final class OwnVocabulary {

    private final VocabularyRegistry vocabulary;
    private final TypedPairs pairs;
    private final Annotations annotations;
    private final Diagnostics diagnostics;

    /** Every vocabulary of {@code kind} on {@code element} that was generated for {@code facade}. */
    List<AnnotationMirror> findAll(Element element, VocabularyKind kind, TypeElement facade) {
        List<AnnotationMirror> own = new ArrayList<>();
        for (AnnotationMirror mirror : vocabulary.findAll(element, kind)) {
            if (owns(element, mirror, facade)) {
                own.add(mirror);
            }
        }
        return own;
    }

    /**
     * Whether {@code facade} is the machine {@code mirror} was generated for, and {@code SG606} at it when
     * another one was. The vocabulary of two machines over the same states is interchangeable to the compiler
     * and is not interchangeable here: each declaration belongs to the graph whose name it carries.
     */
    private boolean owns(Element element, AnnotationMirror mirror, TypeElement facade) {
        if (pairs.generatedFor(mirror, facade)) {
            return true;
        }
        TypeElement declaration = (TypeElement) mirror.getAnnotationType().asElement();
        AnnotationMirror metadata = annotations.find(declaration, GeneratedVocabulary.class).orElseThrow();
        TypeMirror machine = TypedValues.classLiteral(annotations.value(metadata,
                AnnotationElement.GeneratedVocabulary.MACHINE));
        DiagnosticAnchor.of(element, mirror).report(diagnostics, DiagnosticCode.SG606, declaration.getQualifiedName()
                + " is the vocabulary of " + machine + ", not of " + facade.getQualifiedName());
        return false;
    }
}
