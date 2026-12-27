package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.internal.GeneratedVocabulary;
import io.github.graphmaquina.annotation.internal.VocabularyKind;
import io.github.graphmaquina.codegen.manifest.CompileManifest;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Container;
import io.github.graphmaquina.codegen.vocabulary.VocabularyAnnotation;
import io.github.graphmaquina.processor.model.ElementNames;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.Elements;

/**
 * Finds the generated vocabulary applied to a declaration.
 *
 * <p>An annotation is recognized by the {@link GeneratedVocabulary} metadata its own annotation type carries and
 * only when the compilation's manifest lists that type, never by its simple name: an application may declare its
 * own {@code Transition} and it is not vocabulary. Repeated declarations are read through their container, so a
 * {@code Transitions} yields its {@code Transition} values in the order the declaration spells them.</p>
 */
final class VocabularyRegistry {

    private final Set<TypeName> generated;
    private final Annotations annotations;

    VocabularyRegistry(CompileManifest manifest, Elements elements) {
        this.generated = manifest.annotationTypes();
        this.annotations = new Annotations(elements);
    }

    /**
     * Every annotation of {@code kind} applied to {@code element}, direct occurrences and the ones held by the
     * repeatable container of that kind alike, in declaration order.
     */
    List<AnnotationMirror> findAll(Element element, VocabularyKind kind) {
        Optional<VocabularyKind> container = VocabularyAnnotation.of(kind).container()
                .map(VocabularyAnnotation::kind);
        List<AnnotationMirror> found = new ArrayList<>();
        for (AnnotationMirror mirror : element.getAnnotationMirrors()) {
            Optional<VocabularyKind> declared = kindOf(mirror);
            if (declared.isEmpty()) {
                continue;
            }
            if (declared.get() == kind) {
                found.add(mirror);
            } else if (declared.equals(container)) {
                for (AnnotationMirror repeated : annotations.<Container>values(mirror).annotations(Container.VALUE)) {
                    if (kindOf(repeated).filter(nested -> nested == kind).isPresent()) {
                        found.add(repeated);
                    }
                }
            }
        }
        return List.copyOf(found);
    }

    /** The role {@code mirror} plays, or empty when its type is not vocabulary the manifest lists. */
    private Optional<VocabularyKind> kindOf(AnnotationMirror mirror) {
        TypeElement type = (TypeElement) mirror.getAnnotationType().asElement();
        if (!generated.contains(ElementNames.type(type))) {
            return Optional.empty();
        }
        return annotations.vocabularyKind(type);
    }
}
