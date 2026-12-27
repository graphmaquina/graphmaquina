package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import java.lang.annotation.Annotation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.ProcessingEnvironment;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;

/**
 * Runs the real {@link StateGraphProcessor} unchanged behind delegates that count what scales with the size of a
 * compilation: how many times each round is scanned for annotated elements, and for which annotations, how many
 * times the members of each type are listed, how many times the values of each annotation are read, and how many
 * times the direct supertypes of each type are asked for. It is public because javac instantiates a processor
 * reflectively from the name given to {@code -processor}, and javac loads it through a loader that delegates to the
 * test's, so the counts are the test's own.
 */
public final class CountingProcessor extends AbstractProcessor {

    /** The calls of {@code getElementsAnnotatedWith} and {@code getElementsAnnotatedWithAny}, one entry per round. */
    static final List<Integer> SCANS_PER_ROUND = new ArrayList<>();

    /** The annotations each of those calls looked for, one list per round in the order of the calls. */
    static final List<List<Set<TypeName>>> SCANNED_PER_ROUND = new ArrayList<>();

    /** The calls of {@code Elements.getAllMembers}, by the type whose members were listed. */
    static final Map<TypeName, Integer> MEMBER_LISTINGS = new LinkedHashMap<>();

    /** The calls of {@code Elements.getElementValuesWithDefaults}, by the annotation whose values were read. */
    static final Map<ReadAnnotation, Integer> VALUE_READINGS = new LinkedHashMap<>();

    /** The calls of {@code Types.directSupertypes}, by the type whose direct supertypes were asked for. */
    static final Map<RenderedType, Integer> SUPERTYPE_QUERIES = new LinkedHashMap<>();

    private static final Method ALL_MEMBERS =
            called(Elements.class, (Elements elements) -> elements.getAllMembers(null));
    private static final Method VALUES_WITH_DEFAULTS =
            called(Elements.class, (Elements elements) -> elements.getElementValuesWithDefaults(null));
    private static final Method DIRECT_SUPERTYPES =
            called(Types.class, (Types types) -> types.directSupertypes(null));

    private final StateGraphProcessor delegate = new StateGraphProcessor();

    /** One annotation of an element: its type, and its mirror as javac renders it, values included. */
    record ReadAnnotation(TypeName type, String mirrorText) {

        private static ReadAnnotation of(AnnotationMirror mirror) {
            return new ReadAnnotation(name((TypeElement) mirror.getAnnotationType().asElement()), mirror.toString());
        }
    }

    /** {@code round}, which answers every call, adding to {@code scans} the annotations each scan looks for. */
    private record CountedRound(RoundEnvironment round, List<Set<TypeName>> scans) implements RoundEnvironment {

        @Override
        public boolean processingOver() {
            return round.processingOver();
        }

        @Override
        public boolean errorRaised() {
            return round.errorRaised();
        }

        @Override
        public Set<? extends Element> getRootElements() {
            return round.getRootElements();
        }

        @Override
        public Set<? extends Element> getElementsAnnotatedWith(TypeElement annotation) {
            scans.add(Set.of(name(annotation)));
            return round.getElementsAnnotatedWith(annotation);
        }

        @Override
        public Set<? extends Element> getElementsAnnotatedWithAny(TypeElement... annotations) {
            scans.add(Arrays.stream(annotations).map(CountingProcessor::name).collect(Collectors.toSet()));
            return round.getElementsAnnotatedWithAny(annotations);
        }

        @Override
        public Set<? extends Element> getElementsAnnotatedWith(Class<? extends Annotation> annotation) {
            scans.add(Set.of(TypeName.of(annotation)));
            return round.getElementsAnnotatedWith(annotation);
        }

        @Override
        public Set<? extends Element> getElementsAnnotatedWithAny(Set<Class<? extends Annotation>> annotations) {
            scans.add(annotations.stream().map(TypeName::of).collect(Collectors.toSet()));
            return round.getElementsAnnotatedWithAny(annotations);
        }
    }

    /** Forgets the counts of a previous compilation. */
    static void reset() {
        SCANS_PER_ROUND.clear();
        SCANNED_PER_ROUND.clear();
        MEMBER_LISTINGS.clear();
        VALUE_READINGS.clear();
        SUPERTYPE_QUERIES.clear();
    }

    @Override
    public synchronized void init(ProcessingEnvironment environment) {
        super.init(environment);
        Elements elements = counted(environment.getElementUtils());
        Types types = counted(environment.getTypeUtils());
        delegate.init(proxy(ProcessingEnvironment.class, (Object self, Method method, Object[] arguments) -> {
            if (method.getReturnType() == Elements.class) {
                return elements;
            }
            return method.getReturnType() == Types.class ? types : forward(environment, method, arguments);
        }));
    }

    /** {@code elements}, counting the listings of members and the readings of annotation values. */
    private static Elements counted(Elements elements) {
        return proxy(Elements.class, (Object self, Method method, Object[] arguments) -> {
            if (method.equals(ALL_MEMBERS)) {
                MEMBER_LISTINGS.merge(name((TypeElement) arguments[0]), 1, Integer::sum);
            }
            if (method.equals(VALUES_WITH_DEFAULTS)) {
                VALUE_READINGS.merge(ReadAnnotation.of((AnnotationMirror) arguments[0]), 1, Integer::sum);
            }
            return forward(elements, method, arguments);
        });
    }

    /** {@code types}, counting the queries of direct supertypes. */
    private static Types counted(Types types) {
        return proxy(Types.class, (Object self, Method method, Object[] arguments) -> {
            if (method.equals(DIRECT_SUPERTYPES)) {
                SUPERTYPE_QUERIES.merge(new RenderedType(arguments[0].toString()), 1, Integer::sum);
            }
            return forward(types, method, arguments);
        });
    }

    @Override
    public Set<String> getSupportedAnnotationTypes() {
        return delegate.getSupportedAnnotationTypes();
    }

    @Override
    public Set<String> getSupportedOptions() {
        return delegate.getSupportedOptions();
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return delegate.getSupportedSourceVersion();
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
        List<Set<TypeName>> scans = new ArrayList<>();
        boolean claimed = delegate.process(annotations, new CountedRound(round, scans));
        SCANS_PER_ROUND.add(scans.size());
        SCANNED_PER_ROUND.add(List.copyOf(scans));
        return claimed;
    }

    private static TypeName name(TypeElement type) {
        return new TypeName(type.getQualifiedName().toString());
    }

    /** The method of {@code type} that {@code call} calls, so that the compiler checks its name. */
    private static <T> Method called(Class<T> type, Consumer<T> call) {
        AtomicReference<Method> called = new AtomicReference<>();
        call.accept(proxy(type, (Object self, Method method, Object[] arguments) -> {
            called.set(method);
            return null;
        }));
        return called.get();
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(CountingProcessor.class.getClassLoader(), new Class<?>[] {type},
                handler));
    }

    private static Object forward(Object target, Method method, Object[] arguments) throws Throwable {
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }
}
