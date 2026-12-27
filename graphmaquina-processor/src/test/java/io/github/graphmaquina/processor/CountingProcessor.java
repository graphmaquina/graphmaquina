package io.github.graphmaquina.processor;

import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.ProcessingEnvironment;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;

/**
 * Runs the real {@link StateGraphProcessor} unchanged behind proxies that count what scales with the size of a
 * compilation: how many times each round is scanned for annotated elements, and for which annotations, how many
 * times the members of each type are listed, how many times the values of each annotation are read, and how many
 * times the direct supertypes of each type are asked for. It is public because javac instantiates a processor
 * reflectively from the name given to {@code -processor}, and javac loads it through a loader that delegates to the
 * test's, so the counts are the test's own.
 */
public final class CountingProcessor extends AbstractProcessor {

    /** The calls of {@code getElementsAnnotatedWith} and {@code getElementsAnnotatedWithAny}, one entry per round. */
    static final List<Integer> SCANS_PER_ROUND = new ArrayList<>();

    /**
     * What each of those calls asked for, one list per round in the order of the calls: the qualified name of the
     * annotation a scan looks for, or the names of the annotations a scan for any of several looks for.
     */
    static final List<List<String>> SCANNED_PER_ROUND = new ArrayList<>();

    /** The calls of {@code Elements.getAllMembers}, by the type whose members were listed. */
    static final Map<TypeName, Integer> MEMBER_LISTINGS = new LinkedHashMap<>();

    /**
     * The calls of {@code Elements.getElementValuesWithDefaults}, by the annotation whose values were read, as its
     * mirror renders it, values included.
     */
    static final Map<String, Integer> VALUE_READINGS = new LinkedHashMap<>();

    /** The calls of {@code Types.directSupertypes}, by the type whose direct supertypes were asked for. */
    static final Map<RenderedType, Integer> SUPERTYPE_QUERIES = new LinkedHashMap<>();

    private final StateGraphProcessor delegate = new StateGraphProcessor();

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
            if (method.getName().equals("getElementUtils")) {
                return elements;
            }
            return method.getName().equals("getTypeUtils") ? types : forward(environment, method, arguments);
        }));
    }

    /** {@code elements}, counting the listings of members and the readings of annotation values. */
    private static Elements counted(Elements elements) {
        return proxy(Elements.class, (Object self, Method method, Object[] arguments) -> {
            if (method.getName().equals("getAllMembers") && arguments[0] instanceof TypeElement type) {
                MEMBER_LISTINGS.merge(new TypeName(type.getQualifiedName().toString()), 1, Integer::sum);
            }
            if (method.getName().equals("getElementValuesWithDefaults")) {
                VALUE_READINGS.merge(arguments[0].toString(), 1, Integer::sum);
            }
            return forward(elements, method, arguments);
        });
    }

    /** {@code types}, counting the queries of direct supertypes. */
    private static Types counted(Types types) {
        return proxy(Types.class, (Object self, Method method, Object[] arguments) -> {
            if (method.getName().equals("directSupertypes")) {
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
        int[] scans = {0};
        List<String> scanned = new ArrayList<>();
        RoundEnvironment counted = proxy(RoundEnvironment.class, (Object self, Method method, Object[] arguments) -> {
            if (method.getName().startsWith("getElementsAnnotatedWith")) {
                scans[0]++;
                scanned.add(described(arguments[0]));
            }
            return forward(round, method, arguments);
        });
        boolean claimed = delegate.process(annotations, counted);
        SCANS_PER_ROUND.add(scans[0]);
        SCANNED_PER_ROUND.add(List.copyOf(scanned));
        return claimed;
    }

    /** The annotation, or the annotations, a scan asked for, by qualified name. */
    private static String described(Object asked) {
        if (asked instanceof Class<?> type) {
            return type.getCanonicalName();
        }
        if (asked instanceof TypeElement type) {
            return type.getQualifiedName().toString();
        }
        List<String> names = new ArrayList<>();
        for (Object each : asked instanceof Object[] array ? List.of(array) : (Collection<?>) asked) {
            names.add(described(each));
        }
        return "any of " + names;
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
