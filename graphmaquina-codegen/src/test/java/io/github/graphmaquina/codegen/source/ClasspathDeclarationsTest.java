package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.FxSources;
import io.github.graphmaquina.codegen.fixture.Jdk;
import io.github.graphmaquina.codegen.fixture.Shop;
import io.github.graphmaquina.codegen.fixture.Unnamed;
import io.github.graphmaquina.codegen.model.GraphDescriptor;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.name.TypeParameterName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.lang.model.element.ElementKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies that classpath headers are materialized into the same declaration model as source headers. */
class ClasspathDeclarationsTest {

    private static final TypeName BOX = new TypeName("p.Box");
    private static final TypeName BOX_INNER = new TypeName("p.Box.Inner");
    private static final TypeName MODEL = new TypeName("p.Model");
    private static final TypeName LIB = new TypeName("p.Lib");
    private static final String LIB_SOURCE = "package p;\npublic class Lib {}\n";
    /** The name of a classpath entry that holds {@link #NOT_A_JAR}. */
    private static final String CORRUPT = "corrupt.jar";
    private static final String NOT_A_JAR = "this is not a jar";

    @TempDir
    Path directory;

    @Test
    void materializesGenericOwnerIdentityAndSupertypesFromTheClasspath() {
        try (ClasspathDeclarations declarations = ClasspathDeclarations.open(SourceFiles.classpath())) {
            TypeHeader machine = declarations.find(new TypeName("io.github.graphmaquina.api.Machine")).orElseThrow();
            assertEquals(ElementKind.INTERFACE, machine.kind());
            assertEquals(List.of(new TypeParameterName("E"), new TypeParameterName("S"), new TypeParameterName("T")),
                    machine.typeParameters());
            assertEquals(Optional.empty(), machine.origin());
            assertTrue(machine.members().stream().anyMatch(member ->
                    member.name().equals(new MemberName("transitionsFrom"))));
        }
    }

    @Test
    void materializesABinaryGenericBaseAndItsSpecializedSupertype() {
        Path jar = SourceFiles.compileToJar(directory, Map.of(Fx.BASE, FxSources.BASE));
        List<Path> classpath = new ArrayList<>(SourceFiles.classpath());
        classpath.add(jar);
        try (ClasspathDeclarations declarations = ClasspathDeclarations.open(classpath)) {
            TypeHeader base = declarations.find(Fx.BASE).orElseThrow();
            assertEquals(List.of(new TypeParameterName("T"), new TypeParameterName("U"), new TypeParameterName("V")),
                    base.typeParameters());
            assertEquals(List.of(new TypeUse.Declared(new SpelledName("io.github.graphmaquina.api.Machine"),
                            List.of(new TypeUse.Variable(new TypeParameterName("T"), key(Fx.BASE, 0)),
                                    new TypeUse.Variable(new TypeParameterName("U"), key(Fx.BASE, 1)),
                                    new TypeUse.Variable(new TypeParameterName("V"), key(Fx.BASE, 2))),
                            Optional.empty())),
                    base.supertypes());
        }
    }

    @Test
    void keepsTheGenericOwnerOfAnInnerMemberTypeReadFromABinary() {
        Path jar = SourceFiles.compileToJar(directory,
                Map.of(BOX, """
                    package p;
                    public class Box<T> {
                        public class Inner<U> {
                            public T outer() { return null; }
                            public U inner() { return null; }
                        }
                    }
                    """),
                directory.resolve("box.jar"));
        List<Path> classpath = new ArrayList<>(SourceFiles.classpath());
        classpath.add(jar);
        try (DeclarationIndex index = DeclarationIndex.open(List.of(), classpath)) {
            TypeHeader inner = index.find(BOX_INNER).orElseThrow();
            TypeUse outer = member(inner, new MemberName("outer")).type();
            TypeUse own = member(inner, new MemberName("inner")).type();
            assertEquals(new TypeUse.Variable(new TypeParameterName("T"), key(BOX, 0)), outer);
            assertEquals(new TypeUse.Variable(new TypeParameterName("U"), key(BOX_INNER, 0)), own);

            Map<TypeParameterKey, TypeUse> environment =
                    Map.of(key(BOX, 0), TypeUse.Declared.of(Jdk.STRING));
            assertEquals(Jdk.RENDERED_STRING, index.substitute(outer, environment).render());
            assertEquals(new RenderedType("U"), index.substitute(own, environment).render());
            assertEquals(new RenderedType("p.Box<java.lang.String>.Inner<java.lang.Integer>"),
                    index.substitute(new TypeUse.Declared(SpelledName.of(BOX_INNER),
                                    List.of(TypeUse.Declared.of(new TypeName("java.lang.Integer"))),
                                    Optional.of(new TypeUse.Declared(SpelledName.of(BOX),
                                            List.of(new TypeUse.Variable(new TypeParameterName("T"), key(BOX, 0))),
                                            Optional.empty()))),
                            environment).render());
        }
    }

    @Test
    void failsWithJavacsOwnErrorWhenAClasspathEntryCannotBeRead() {
        Path corrupt = directory.resolve(CORRUPT);
        try {
            Files.writeString(corrupt, NOT_A_JAR, StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }

        CodegenException failure = assertThrows(CodegenException.class,
                () -> ClasspathDeclarations.open(List.of(corrupt)).close());

        assertEquals(DiagnosticCode.SG601, failure.code());
        assertTrue(failure.getMessage().startsWith("the classpath headers cannot be read: "),
                failure.getMessage());
        assertTrue(failure.getMessage().contains(CORRUPT), failure.getMessage());
        assertTrue(failure.getMessage().contains("zip END header not found"), failure.getMessage());
        assertEquals(Optional.empty(), failure.location());
    }

    /**
     * A class of the unnamed package is found by its name, and so is a member type of it; code of a named package can
     * name neither, so neither is a type of a named package.
     */
    @Test
    void findsTheTypesOfTheUnnamedPackageApartFromThoseOfNamedOnes() {
        Path jar = SourceFiles.compileToJar(directory,
                Map.of(new TypeName("Model"), "public class Model { public static class Order {} }"),
                directory.resolve("model.jar"));
        try (ClasspathDeclarations declarations = ClasspathDeclarations.open(List.of(jar))) {
            for (TypeName name : List.of(new TypeName("Model"), new TypeName("Model.Order"))) {
                TypeHeader found = declarations.find(name).orElseThrow();
                assertEquals(name, found.canonicalName());
                assertEquals(new PackageName(""), declarations.packageOf(found));
                assertEquals(Optional.of(found), declarations.unnamed(name));
                assertEquals(Optional.empty(), declarations.named(name), name::value);
            }
        }
    }

    /** At a release without modules, a type of a package is still told apart from the class named like the package. */
    @Test
    void findsATypeBesideAClassNamedLikeItsPackageAtReleaseEight() {
        TypeName order = new TypeName("shop.Model.Order");
        Path jar = SourceFiles.compileToJar(directory, Map.of(
                Unnamed.SHOP, "public class shop { public static class Model {} }",
                new TypeName("shop.Model"), "package shop; public class Model { public static class Order {} }"),
                directory.resolve("shop.jar"));
        try (ClasspathDeclarations declarations =
                ClasspathDeclarations.open(List.of(jar), 8, StandardCharsets.UTF_8)) {
            TypeHeader found = declarations.named(order).orElseThrow();

            assertEquals(Shop.PACKAGE, declarations.packageOf(found));
            assertEquals(Optional.empty(), declarations.unnamed(order));
        }
    }

    /** The headers are those of the classes that compiled sources see, never of a source a classpath entry holds. */
    @Test
    void readsNoSourceOfTheClasspath() {
        SourceFiles.write(directory, Map.of(LIB, LIB_SOURCE));
        try (ClasspathDeclarations declarations = ClasspathDeclarations.open(List.of(directory))) {
            assertEquals(Optional.empty(), declarations.find(LIB));
        }
    }

    /**
     * One declaration reads the same from its source and from its class file: the class literals of its annotations,
     * alone, in an array or after the name of an element, and the identity of the type parameters of each method.
     */
    @Test
    void readsOneDeclarationAlikeFromItsSourceAndFromItsClassFile() {
        Map<TypeName, String> sources = Map.of(
                new TypeName("p.Uses"),
                    "package p; public @interface Uses { Class<?>[] value(); Class<?> by() default void.class; }",
                MODEL, """
                    package p;
                    @Uses(value = {java.lang.String.class, int[].class}, by = java.util.List.class)
                    public class Model {
                        @Uses(p.Model.class)
                        public <K, V> V first(K key) { return null; }
                        @Uses({})
                        public <K, V> V second(K key) { return null; }
                    }
                    """);
        MemberName firstMethod = new MemberName("first");
        MemberName secondMethod = new MemberName("second");
        Path jar = SourceFiles.compileToJar(directory, sources, directory.resolve("model.jar"));
        List<SourceUnit> units = SourceDeclarations.parse(directory, SourceFiles.write(directory, sources));
        try (DeclarationIndex read = DeclarationIndex.open(units, List.of());
                DeclarationIndex compiled = DeclarationIndex.open(List.of(), List.of(jar))) {
            for (DeclarationIndex index : List.of(read, compiled)) {
                TypeHeader model = index.find(MODEL).orElseThrow();
                assertEquals(List.of(new SpelledName("java.lang.String"), new SpelledName("int[]"),
                        new SpelledName("java.util.List")),
                        model.markers().get(0).classLiterals());
                TypeHeader.Member first = member(model, firstMethod);
                assertEquals(List.of(SpelledName.of(MODEL)), first.markers().get(0).classLiterals());
                assertEquals(new TypeUse.Variable(new TypeParameterName("V"),
                        new TypeParameterKey(new TypeParameterKey.OfMethod(MODEL,
                                firstMethod, List.of(new RenderedType("K"))), 1)), first.type());
                assertEquals(List.of(new TypeUse.Variable(new TypeParameterName("K"),
                        new TypeParameterKey(new TypeParameterKey.OfMethod(MODEL,
                                secondMethod, List.of(new RenderedType("K"))), 0))),
                        member(model, secondMethod).parameterTypes());
            }
        }
    }

    /** Closing the headers closes the jars javac read them from, which Windows otherwise keeps locked. */
    @Test
    void closesTheJarsItRead() {
        WatchedFileSystem files = new WatchedFileSystem(Optional.empty());
        ClasspathDeclarations declarations = ClasspathDeclarations.open(List.of(files.watch(library())));
        assertTrue(declarations.find(LIB).isPresent());
        assertTrue(files.opened() > files.closed(), "no jar is open");

        declarations.close();

        assertEquals(files.opened(), files.closed());
    }

    /** A classpath that cannot be read holds none of its jars open, and says what kept it from closing one. */
    @Test
    void closesTheJarsOfAClasspathItCannotRead() throws IOException {
        Path corrupt = Files.writeString(directory.resolve(CORRUPT), NOT_A_JAR);
        IOException closing = new IOException("the disk is gone");
        WatchedFileSystem files = new WatchedFileSystem(Optional.of(closing));

        CodegenException failure = assertThrows(CodegenException.class,
                () -> ClasspathDeclarations.open(List.of(files.watch(library()), corrupt)));

        assertEquals(DiagnosticCode.SG601, failure.code());
        assertTrue(files.opened() > 0, "no jar was opened");
        assertEquals(files.opened(), files.closed());
        assertEquals(List.of(closing), List.of(failure.getSuppressed()));
    }

    /** A jar that declares {@code p.Lib}. */
    private Path library() {
        return SourceFiles.compileToJar(directory.resolve("library"),
                Map.of(LIB, LIB_SOURCE), directory.resolve("library.jar"));
    }

    private static TypeHeader.Member member(TypeHeader header, MemberName name) {
        return header.members().stream()
                .filter(candidate -> candidate.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("no member " + name));
    }

    @Test
    void resolvesTheGraphWhenTheGenericBaseOnlyExistsAsABinary() {
        Path jar = SourceFiles.compileToJar(directory, Map.of(Fx.BASE, FxSources.BASE));
        Map<TypeName, String> sources = Map.of(
                Fx.STATUS, FxSources.STATUS,
                Fx.DOC_TRANSITION, FxSources.DOC_TRANSITION,
                Fx.ORDER, FxSources.ORDER,
                Fx.ORDERS, FxSources.ORDERS_THROUGH_BASE);
        Path project = directory.resolve("project");
        List<Path> files = SourceFiles.write(project, sources);
        List<Path> classpath = new ArrayList<>(SourceFiles.classpath());
        classpath.add(jar);

        List<SourceUnit> units = SourceDeclarations.parse(project, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, classpath)) {
            GraphDescriptor descriptor = MachineHeaders.resolve(index, Fx.ORDERS);
            assertEquals(Fx.RENDERED_ORDER, descriptor.entityType());
            assertEquals(Fx.STATUS, descriptor.stateType());
            assertEquals(List.of(Fx.NEW, Fx.DONE), descriptor.states());
            assertEquals(Fx.DOC_TRANSITION, descriptor.transitionType());
            assertEquals(List.of(Fx.SUBMIT, Fx.PUBLISH, Fx.ARCHIVE), descriptor.transitions());
        }
    }

    @Test
    void resolvesANestedTypeInheritedFromABinaryOwner() {
        TypeName probe = new TypeName("fx.Probe");
        Path jar = SourceFiles.compileToJar(directory,
                Map.of(new TypeName("p.Base"), """
                    package p;
                    public class Base {
                        public static class Nested {}
                    }
                    """,
                    new TypeName("p.Child"), "package p; public class Child extends Base {}"),
                directory.resolve("hierarchy.jar"));
        Path project = directory.resolve("project");
        List<Path> files = SourceFiles.write(project,
                Map.of(probe, "package fx; import p.Child; public class Probe { Child held; }"));
        List<Path> classpath = new ArrayList<>(SourceFiles.classpath());
        classpath.add(jar);

        List<SourceUnit> units = SourceDeclarations.parse(project, files);
        try (DeclarationIndex index = DeclarationIndex.open(units, classpath)) {
            TypeHeader header = index.find(probe).orElseThrow();
            assertEquals(Optional.empty(), index.find(new TypeName("p.Child.Nested")));
            assertEquals(new TypeName("p.Base.Nested"),
                    index.resolve(header, new SpelledName("Child.Nested")).orElseThrow().canonicalName());
        }
    }

    /** The type parameter at {@code position} of the type {@code owner}. */
    private static TypeParameterKey key(TypeName owner, int position) {
        return new TypeParameterKey(new TypeParameterKey.OfType(owner), position);
    }
}
