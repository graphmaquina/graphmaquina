package io.github.graphmaquina.codegen.fixture;

import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** The names that several fixtures give to types of a package that is neither {@code fx} nor {@code shop}. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class OtherPackages {

    /** The compilation of a library that another project publishes. */
    public static final CompilationId LIBRARY = new CompilationId("other:lib:main");

    /** The root of the packages of the library itself, as a source spells it. */
    public static final SpelledName GRAPHMAQUINA = new SpelledName("io.github.graphmaquina");

    public static final TypeName LIB_BASE = new TypeName("lib.Base");
    /** The machine of a producer. */
    public static final TypeName PAYMENTS = new TypeName("pay.Payments");
    /** The source of a package of its own that uses what was generated. */
    public static final TypeName TYPED_USAGE = new TypeName("use.TypedUsage");
    /** A type named like {@link Fx#DOCS_GRAPH}, in a package that ends like its package. */
    public static final TypeName LEGACY_DOCS_GRAPH = new TypeName("legacy.fx.DocsGraph");
    /** An enum of a package one of whose segments starts in upper case. */
    public static final TypeName ACME_TRANSITION = new TypeName("com.Acme.docs.DocTransition");
}
