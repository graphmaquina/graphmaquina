package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The input of an operation keeps, in the compiled companion, the very type its facade declares. */
class RenderedInputTypesTest {

    @Test
    void anUnboundedWildcardIsKept() throws ReflectiveOperationException {
        assertEquals("java.util.Map<?, java.util.List<?>>",
                publish(new RenderedType("java.util.Map<?, java.util.List<?>>"), Map.class)
                        .getGenericParameterTypes()[1].getTypeName());
    }

    @Test
    void aTypeAnnotationWithoutValuesIsKept() throws ReflectiveOperationException {
        Annotation[] annotations = publish(new RenderedType("java.util.@Mark Collection<String>"), Collection.class)
                .getAnnotatedParameterTypes()[1].getAnnotations();

        assertEquals(List.of("fx.Mark"), List.of(annotations).stream()
                .map((Annotation annotation) -> annotation.annotationType().getName()).toList());
    }

    /**
     * The method of the companion that implements an operation whose input is a {@code type}, erased to {@code raw}.
     */
    private static Method publish(RenderedType type, Class<?> raw) throws ReflectiveOperationException {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(new TypeName("fx.Mark"), """
                package fx;
                import java.lang.annotation.ElementType;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import java.lang.annotation.Target;
                @Target(ElementType.TYPE_USE)
                @Retention(RetentionPolicy.RUNTIME)
                public @interface Mark { }
                """);
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(FacadeTexts.PUBLISH_OPERATION,
                FacadeTexts.publishTaking(type)));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertTrue(result.success(), result.describe());
        return CompanionMembers.publishing(result, raw);
    }
}
