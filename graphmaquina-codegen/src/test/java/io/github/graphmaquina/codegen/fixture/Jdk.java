package io.github.graphmaquina.codegen.fixture;

import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * The names of the types of the Java language and of the JDK that the fixtures use, written out as a source spells them
 * and not computed from the class, which is what the generator's own factories do.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class Jdk {

    public static final TypeName STRING = new TypeName("java.lang.String");
    public static final TypeName LIST = new TypeName("java.util.List");

    /** {@link #STRING} as a parameter or an entity renders it. */
    public static final RenderedType RENDERED_STRING = new RenderedType("java.lang.String");
    public static final RenderedType VOID = new RenderedType("void");
}
