package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.TypeName;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.TypeElement;
import lombok.AccessLevel;
import lombok.Getter;

/**
 * Stands for another processor of the compilation that generates sources, each one in the first round that has the
 * type it waits for, which every processor then sees as new types in the next round. It is public and top-level
 * because javac instantiates a processor reflectively from the name given to {@code -processor}; a test hands it its
 * sources first.
 */
public final class AnotherProcessor extends AbstractProcessor {

    private static final Map<TypeName, String> SOURCES = new LinkedHashMap<>();
    private static final Map<TypeName, TypeName> AWAITED = new LinkedHashMap<>();

    /** How many rounds javac has run since a test last handed over the sources to generate. */
    @Getter(AccessLevel.PACKAGE)
    private static int rounds;

    private final Set<TypeName> written = new HashSet<>();

    /** The sources, by the type each declares, that the next compilation generates in its first round. */
    static void generates(Map<TypeName, String> sources) {
        SOURCES.clear();
        SOURCES.putAll(sources);
        AWAITED.clear();
        rounds = 0;
    }

    /** One more source, which the next compilation generates in the first round that has the type {@code awaited}. */
    static void generatesAfter(TypeName awaited, TypeName type, String source) {
        SOURCES.put(type, source);
        AWAITED.put(type, awaited);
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
        rounds++;
        for (Map.Entry<TypeName, String> source : SOURCES.entrySet()) {
            TypeName awaited = AWAITED.getOrDefault(source.getKey(), TypeName.of(Object.class));
            if (processingEnv.getElementUtils().getTypeElement(awaited.value()) != null
                    && written.add(source.getKey())) {
                write(source.getKey(), source.getValue());
            }
        }
        return false;
    }

    private void write(TypeName type, String source) {
        try (Writer writer = processingEnv.getFiler().createSourceFile(type.value()).openWriter()) {
            writer.write(source);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
