package io.github.graphmaquina.processor;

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

/**
 * Stands for another processor of the compilation that generates sources, each one in the first round that has the
 * type it waits for, which every processor then sees as new types in the next round. It is public and top-level
 * because javac instantiates a processor reflectively from the name given to {@code -processor}; a test hands it its
 * sources first.
 */
public final class AnotherProcessor extends AbstractProcessor {

    private static final Map<String, String> SOURCES = new LinkedHashMap<>();
    private static final Map<String, String> AWAITED = new LinkedHashMap<>();

    private static int rounds;

    private final Set<String> written = new HashSet<>();

    /** The sources, by qualified name, that the next compilation generates in its first round. */
    static void generates(Map<String, String> sources) {
        SOURCES.clear();
        SOURCES.putAll(sources);
        AWAITED.clear();
        rounds = 0;
    }

    /** One more source, which the next compilation generates in the first round that has the type {@code awaited}. */
    static void generatesAfter(String awaited, String name, String source) {
        SOURCES.put(name, source);
        AWAITED.put(name, awaited);
    }

    /** How many rounds javac has run since a test last handed over the sources to generate. */
    static int rounds() {
        return rounds;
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
        for (Map.Entry<String, String> source : SOURCES.entrySet()) {
            String awaited = AWAITED.getOrDefault(source.getKey(), "java.lang.Object");
            if (processingEnv.getElementUtils().getTypeElement(awaited) != null && written.add(source.getKey())) {
                write(source.getKey(), source.getValue());
            }
        }
        return false;
    }

    private void write(String name, String source) {
        try (Writer writer = processingEnv.getFiler().createSourceFile(name).openWriter()) {
            writer.write(source);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
