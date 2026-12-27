package io.github.graphmaquina.codegen.emit;

import io.github.graphmaquina.annotation.internal.GeneratedVocabulary;
import io.github.graphmaquina.annotation.internal.VocabularyKind;
import io.github.graphmaquina.codegen.SharedTypeNames;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Container;
import io.github.graphmaquina.codegen.vocabulary.VocabularyAnnotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;
import lombok.RequiredArgsConstructor;

/**
 * Writes the annotations nested in one vocabulary, a machine's or a pair's, into its source: what
 * {@link MachineVocabularyEmitter} and {@link WatchVocabularyEmitter} write alike.
 */
@RequiredArgsConstructor
final class VocabularyWriter {

    /** Ends the description of an element that may be left out. */
    static final String NO_DEFAULT_SUFFIX = "; none by default";

    /** Ends the description of an element that takes one value and may be left out. */
    static final String AT_MOST_ONE_SUFFIX = ", at most one" + NO_DEFAULT_SUFFIX;

    private final JavaSource source;
    /** The simple name of the vocabulary, which its own annotations write to name one another. */
    private final SimpleName vocabulary;
    /** Whose the vocabulary is, as the arguments of {@code GeneratedVocabulary}. */
    private final String ownerArguments;

    /** The type {@code type}, which plays the part {@code role} in a vocabulary, as an argument of its metadata. */
    static String argumentSource(AnnotationElement.GeneratedVocabulary role, TypeName type) {
        return role.memberName() + " = " + type + ".class";
    }

    /**
     * Writes the documentation comment, the metadata, the target, the retention and the repeatability of
     * {@code annotation}, after a blank line, and opens its body.
     */
    void open(VocabularyAnnotation annotation, String... javadoc) {
        source.line("");
        source.javadoc(javadoc);
        source.line("@" + TypeName.of(GeneratedVocabulary.class) + "(" + ownerArguments + ", "
            + AnnotationElement.GeneratedVocabulary.VALUE.memberName() + " = " + TypeName.of(VocabularyKind.class) + "."
            + annotation.kind().name() + ")");
        source.line("@" + TypeName.of(Target.class) + "(" + targets(annotation) + ")");
        source.line("@" + TypeName.of(Retention.class) + "(" + TypeName.of(RetentionPolicy.class) + "."
            + RetentionPolicy.CLASS.name() + ")");
        annotation.container().ifPresent((VocabularyAnnotation container) ->
            source.line("@" + SharedTypeNames.REPEATABLE + "(" + reference(container) + ".class)"));
        source.line("public @interface " + annotation.simpleName() + " {");
        source.indent();
    }

    /** The one target of {@code annotation}, or any other number of them inside braces. */
    private static String targets(VocabularyAnnotation annotation) {
        List<String> targets = annotation.targets().stream()
                .map((ElementType target) -> TypeName.of(ElementType.class) + "." + target.name()).toList();
        return targets.size() == 1 ? targets.get(0) : "{" + String.join(", ", targets) + "}";
    }

    /** Closes the body of the annotation opened last. */
    void close() {
        source.closeType();
    }

    /** Writes the container of {@code repeated}, whose declarations are the ones of {@code declarersText}. */
    void container(VocabularyAnnotation repeated, String declarersText) {
        open(repeated.container().orElseThrow(), "Holds the repeated {@link " + reference(repeated)
            + "} declarations of " + declarersText + ".");
        element(array(repeated), Container.VALUE, "the repeated declarations");
        close();
    }

    /** {@code annotation} of this vocabulary, as a source of its package names it. */
    SpelledName reference(VocabularyAnnotation annotation) {
        return new SpelledName(vocabulary.value()).select(annotation.simpleName());
    }

    /** An array of the uses of {@code annotation} of this vocabulary. */
    RenderedType array(VocabularyAnnotation annotation) {
        return new RenderedType(reference(annotation).value()).array();
    }

    /**
     * Writes one element the author must give a value, after the documentation comment that says what it holds,
     * {@code description}, which every public member of a generated file carries: the author cannot comment a generated
     * file, and a {@code javadoc} run warns about an element without one.
     */
    void element(RenderedType type, AnnotationElement element, String description) {
        source.line("/** {@return " + description + "} */");
        source.line(type + " " + element.memberName() + "();");
    }

    /** Writes one element the author may leave out, which then holds {@code defaultSource}. */
    void element(RenderedType type, AnnotationElement element, String defaultSource, String description) {
        source.line("/** {@return " + description + "} */");
        source.line(type + " " + element.memberName() + "() default " + defaultSource + ";");
    }

    /** Writes one array element the author may leave empty, after the documentation comment of {@code javadoc}. */
    void array(RenderedType component, AnnotationElement element, String... javadoc) {
        source.javadoc(javadoc);
        source.line(component.array() + " " + element.memberName() + "() default {};");
    }
}
