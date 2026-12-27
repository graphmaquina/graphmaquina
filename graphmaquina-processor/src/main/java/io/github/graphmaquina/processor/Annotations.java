package io.github.graphmaquina.processor;

import io.github.graphmaquina.annotation.internal.GeneratedSymbol;
import io.github.graphmaquina.annotation.internal.GeneratedVocabulary;
import io.github.graphmaquina.annotation.internal.VocabularyKind;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement;
import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.Elements;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * Reads annotation mirrors by element name, defaults included, and unwraps @Repeatable containers. Each lookup by a
 * mirror reads that mirror's values from javac again; a reader that looks up several elements of one mirror reads
 * them once, through {@link #values}, and looks them all up in what that one reading returned.
 */
@RequiredArgsConstructor
final class Annotations {

    private final Elements elements;

    /**
     * The values of one annotation mirror by element name, defaults included, as {@link #values} read them from javac,
     * once. It answers for the one reader call that read it and is never kept, and for the elements {@code E} of the
     * annotation that reader says it reads, so an element of another annotation does not compile.
     */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    static final class Values<E extends AnnotationElement> {

        private final AnnotationMirror mirror;
        private final Map<? extends ExecutableElement, ? extends AnnotationValue> read;

        /**
         * The value of {@code element}, or empty when the mirror carries none: javac refuses an annotation
         * that omits an element without a default, and it leaves that element out of the mirror it hands over.
         */
        Optional<AnnotationValue> find(E element) {
            for (Map.Entry<? extends ExecutableElement, ? extends AnnotationValue> entry : read.entrySet()) {
                if (entry.getKey().getSimpleName().contentEquals(element.memberName().value())) {
                    return Optional.of(entry.getValue());
                }
            }
            return Optional.empty();
        }

        AnnotationValue value(E element) {
            return find(element).orElseThrow(() ->
                    new IllegalArgumentException(
                            mirror.getAnnotationType() + " has no element " + element.memberName()));
        }

        /** The values of an array element; a single non-array value is returned as a one-element list. */
        List<AnnotationValue> array(E element) {
            AnnotationValue value = value(element);
            List<AnnotationValue> values = new ArrayList<>();
            if (value.getValue() instanceof List<?> list) {
                for (Object item : list) {
                    values.add((AnnotationValue) item);
                }
            } else {
                values.add(value);
            }
            return values;
        }

        /** The annotations an array element holds, in its order. */
        List<AnnotationMirror> annotations(E element) {
            List<AnnotationMirror> nested = new ArrayList<>();
            for (AnnotationValue value : array(element)) {
                nested.add((AnnotationMirror) value.getValue());
            }
            return nested;
        }
    }

    Optional<AnnotationMirror> find(Element element, Class<? extends Annotation> type) {
        for (AnnotationMirror mirror : element.getAnnotationMirrors()) {
            if (is(mirror, type)) {
                return Optional.of(mirror);
            }
        }
        return Optional.empty();
    }

    boolean is(AnnotationMirror mirror, Class<? extends Annotation> type) {
        TypeElement declared = (TypeElement) mirror.getAnnotationType().asElement();
        return declared.getQualifiedName().contentEquals(type.getCanonicalName());
    }

    /** The values of {@code mirror}, defaults included, read from javac once for every lookup a reader makes. */
    <E extends AnnotationElement> Values<E> values(AnnotationMirror mirror) {
        return new Values<>(mirror, elements.getElementValuesWithDefaults(mirror));
    }

    /** What the generator recorded on {@code type}, and empty when it is no vocabulary annotation. */
    Optional<Values<AnnotationElement.GeneratedVocabulary>> vocabulary(TypeElement type) {
        return find(type, GeneratedVocabulary.class).map(this::values);
    }

    /** The role of the vocabulary annotation {@code type}, and empty when it is none. */
    Optional<VocabularyKind> vocabularyKind(TypeElement type) {
        return vocabulary(type).map((Values<AnnotationElement.GeneratedVocabulary> metadata) ->
                TypedValues.enumConstant(metadata.value(AnnotationElement.GeneratedVocabulary.VALUE),
                        VocabularyKind.class));
    }

    /** What the generator recorded on {@code type}, and empty when it is no symbol type. */
    Optional<Values<AnnotationElement.GeneratedSymbol>> symbol(TypeElement type) {
        return find(type, GeneratedSymbol.class).map(this::values);
    }
}
