package io.github.graphmaquina.codegen.emit;

import io.github.graphmaquina.annotation.internal.GeneratedVocabulary;
import io.github.graphmaquina.codegen.SharedTypeNames;
import io.github.graphmaquina.codegen.internal.JavaSyntax;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement;
import io.github.graphmaquina.codegen.vocabulary.AnnotationElement.Container;
import io.github.graphmaquina.codegen.vocabulary.VocabularyAnnotation;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;
import java.util.stream.Stream;
import javax.lang.model.element.Modifier;
import lombok.RequiredArgsConstructor;

/**
 * Writes the annotations nested in one vocabulary, a machine's or a pair's, into its source: what
 * {@link MachineVocabularyEmitter} and {@link WatchVocabularyEmitter} write alike.
 */
@RequiredArgsConstructor
final class VocabularyWriter {

    private final JavaSource source;
    /** The simple name of the vocabulary, which its own annotations write to name one another. */
    private final SimpleName vocabulary;
    /** Whose the vocabulary is, as the arguments of {@code GeneratedVocabulary}. */
    private final String ownerArguments;

    /** The type {@code type}, which plays the part {@code role} in a vocabulary, as an argument of its metadata. */
    static String argumentSource(AnnotationElement.GeneratedVocabulary role, TypeName type) {
        return argumentSource(role, JavaSyntax.renderClassLiteral(type));
    }

    /** {@code valueSource} as the argument that gives {@code element} its value. */
    static String argumentSource(AnnotationElement element, String valueSource) {
        return element.memberName() + " = " + valueSource;
    }

    /** {@code description}, of what takes one value and may be left out, with both said at its end. */
    static String describeAtMostOne(String description) {
        return describeOptional(description + ", at most one");
    }

    /** {@code description}, of what may be left out, with that said at its end. */
    private static String describeOptional(String description) {
        return description + "; none by default";
    }

    /**
     * Writes the documentation comment, the metadata, the target, the retention and the repeatability of
     * {@code annotation}, after a blank line, and opens its body.
     */
    void open(VocabularyAnnotation annotation, String... javadoc) {
        source.line("");
        source.javadoc(javadoc);
        source.annotation(TypeName.of(GeneratedVocabulary.class), ownerArguments,
            argumentSource(AnnotationElement.GeneratedVocabulary.VALUE, JavaSyntax.renderConstant(annotation.kind())));
        source.annotation(TypeName.of(Target.class), JavaSyntax.renderConstants(annotation.targets()));
        source.annotation(TypeName.of(Retention.class), JavaSyntax.renderConstant(RetentionPolicy.CLASS));
        annotation.container().ifPresent((VocabularyAnnotation container) ->
            source.annotation(SharedTypeNames.REPEATABLE, JavaSyntax.renderClassLiteral(reference(container))));
        source.line(JavaSyntax.renderModifiers(Modifier.PUBLIC) + "@interface " + annotation.simpleName() + " {");
        source.indent();
    }

    /** Closes the body of the annotation opened last. */
    void close() {
        source.closeType();
    }

    /** Writes the container of {@code repeated}, whose declarations are the ones of {@code declarersText}. */
    void container(VocabularyAnnotation repeated, String declarersText) {
        open(repeated.container().orElseThrow(), "Holds the repeated "
            + JavaSyntax.renderLink(reference(repeated)) + " declarations of " + declarersText + ".");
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
        describe(description);
        source.line(type + " " + element.memberName() + "();");
    }

    /** Writes one element the author may leave out, which then holds {@code absent}. */
    void element(RenderedType type, AnnotationElement element, Enum<?> absent, String description) {
        describe(description);
        withDefault(type, element, JavaSyntax.renderConstant(absent));
    }

    /** Writes one boolean element, which is false unless the author says otherwise, as its description ends saying. */
    void flag(AnnotationElement element, String description) {
        describe(description + "; false by default");
        withDefault(RenderedType.of(boolean.class), element, Boolean.FALSE.toString());
    }

    /**
     * Writes one array element of {@code component} the author may leave empty, whose {@code description} says itself
     * how many values it takes and what none means.
     */
    void array(RenderedType component, AnnotationElement element, String description) {
        describe(description);
        withoutValues(component, element);
    }

    /** Writes one array element the author may leave empty, as its description ends saying. */
    void several(RenderedType component, AnnotationElement element, String description) {
        array(component, element, describeOptional(description));
    }

    /** Writes one array element that takes one value and may be left empty, as its description ends saying. */
    void atMostOne(RenderedType component, AnnotationElement element, String description) {
        array(component, element, describeAtMostOne(description));
    }

    /**
     * Writes one array element the author may leave empty, after a documentation comment that holds {@code javadoc} and
     * then a block tag that says what the element returns, {@code description}.
     */
    void array(RenderedType component, AnnotationElement element, List<String> javadoc, String description) {
        source.javadoc(Stream.concat(javadoc.stream(), Stream.of("", "@return " + description)).toArray(String[]::new));
        withoutValues(component, element);
    }

    /** The element {@code element} of a use of {@code annotation}, as a documentation comment names both. */
    String describeElement(AnnotationElement element, VocabularyAnnotation annotation) {
        return JavaSyntax.renderCode(element.memberName()) + " of a " + JavaSyntax.renderLink(reference(annotation));
    }

    private void describe(String description) {
        source.line("/** {@return " + description + "} */");
    }

    private void withoutValues(RenderedType component, AnnotationElement element) {
        withDefault(component.array(), element, "{}");
    }

    private void withDefault(RenderedType type, AnnotationElement element, String defaultSource) {
        source.line(type + " " + element.memberName() + "() default " + defaultSource + ";");
    }
}
