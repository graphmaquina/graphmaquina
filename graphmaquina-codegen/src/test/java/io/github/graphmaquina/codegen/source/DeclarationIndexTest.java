package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.util.JavacTask;
import io.github.graphmaquina.annotation.GraphAction;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.FxSources;
import io.github.graphmaquina.codegen.fixture.Jdk;
import io.github.graphmaquina.codegen.fixture.OtherPackages;
import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.SpelledName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.SourceFiles.JavacOption;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.VariableElement;
import javax.lang.model.util.ElementFilter;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the types the index says a name means, compared with the ones javac gives the same sources, and what it says
 * of a declaration that has no source position.
 */
class DeclarationIndexTest {

    /** A class of another package than the sources, which a jar declares. */
    /** {@link Fx#BASE}, a generic class with an inner one. */
    private static final String GENERIC_BASE = "package fx; public class Base<T> { public class Inner {} }";

    @TempDir
    Path directory;

    /**
     * An inner type is owned by the supertype that declares it, with the arguments the subtype it is named through
     * passes, wildcards included.
     */
    @Test
    void readsTheOwnerOfAnInheritedInnerTypeAsJavacDoes() {
        assertParameters("Text.Inner text, Upper<Order>.Inner upper, Lower<Order>.Inner lower", "", Map.of(
                Fx.ORDER, FxSources.ORDER,
                Fx.BASE, GENERIC_BASE,
                new TypeName("fx.Text"), "package fx; public class Text extends Base<String> {}",
                new TypeName("fx.Upper"),
                "package fx; public class Upper<T> extends Base<java.util.List<? extends T>> {}",
                new TypeName("fx.Lower"),
                "package fx; public class Lower<T> extends Base<java.util.List<? super T>> {}"),
                List.of("fx.Base<java.lang.String>.Inner",
                        "fx.Base<java.util.List<? extends fx.Order>>.Inner",
                        "fx.Base<java.util.List<? super fx.Order>>.Inner"));
    }

    /**
     * In a hierarchy javac rejects as cyclic, the type an owner passes can be the type whose owner is being read. That
     * one is owned by the raw type, so the walk ends with a type that still says what encloses it.
     */
    @Test
    void takesTheOwnerInsideAnInheritanceCycleRaw() {
        List<SourceUnit> units = SourceDeclarations.parse(directory, SourceFiles.write(directory, Map.of(
                Fx.BASE, GENERIC_BASE,
                Fx.HOST, "package fx; public class Host extends Host.Part { class Part extends Base<Inner> {} }")));
        try (DeclarationIndex index = DeclarationIndex.open(units, List.of())) {
            TypeUse raw = inner(TypeUse.Declared.of(Fx.BASE));

            assertEquals(inner(base(inner(base(raw)))), index.canonicalize(index.find(new TypeName("fx.Host.Part"))
                    .orElseThrow(), TypeUse.Declared.of(new TypeName("Inner"))));
        }
    }

    /** The type {@code fx.Base.Inner} of {@code owner}. */
    private static TypeUse inner(TypeUse owner) {
        return new TypeUse.Declared(new SpelledName("fx.Base.Inner"), List.of(), Optional.of(owner));
    }

    /** The type {@code fx.Base} of {@code argument}. */
    private static TypeUse base(TypeUse argument) {
        return new TypeUse.Declared(SpelledName.of(Fx.BASE), List.of(argument), Optional.empty());
    }

    @Test
    void readsTheBoundsOfAWildcardAsJavacDoes() {
        assertParameters("List<? extends Order> upper, List<? super Order> lower, List<?> any",
                "import java.util.List;", Map.of(Fx.ORDER, FxSources.ORDER),
                List.of("java.util.List<? extends fx.Order>", "java.util.List<? super fx.Order>",
                        "java.util.List<?>"));
    }

    /**
     * An import offers a type only to code that can access it. One of the importing package needs no modifier, and a
     * static import of a method's name does not import the private class of that name beside it, so the name means the
     * package's own type.
     */
    @Test
    void importsTheTypesTheImportingPackageCanAccessAsJavacDoes() {
        assertParameters("Status status, Kind kind", "import fx.Holder.Status;\nimport static lib.Tools.Kind;", Map.of(
                Fx.HOLDER, "package fx; public class Holder { enum Status { OPEN } }",
                new TypeName("fx.Kind"), "package fx; public enum Kind { OWN }",
                new TypeName("lib.Tools"), """
                    package lib;
                    public class Tools {
                        public static void Kind() {}
                        private static class Kind {}
                    }
                    """),
                List.of("fx.Holder.Status", "fx.Kind"));
    }

    /** The implicit import of {@code java.lang} offers its public types only, so javac does not find this one. */
    @Test
    void resolvesNoTypeOfJavaLangThatIsNotPublic() {
        List<SourceUnit> units = SourceDeclarations.parse(directory,
                SourceFiles.write(directory, Map.of(Fx.ORDER, FxSources.ORDER)));
        try (DeclarationIndex index = DeclarationIndex.open(units, List.of())) {
            TypeHeader order = index.find(Fx.ORDER).orElseThrow();

            assertTrue(index.find(new TypeName("java.lang.AbstractStringBuilder")).isPresent());
            assertEquals(Optional.empty(), index.resolve(order, new SpelledName("AbstractStringBuilder")));
            assertEquals(new TypeName("java.lang.StringBuilder"),
                    index.resolve(order, new SpelledName("StringBuilder")).orElseThrow().canonicalName());
        }
    }

    /** A header a caller built has no source position, and still belongs to the package javac finds its name in. */
    @Test
    void resolvesNamesInAHeaderTheCallerBuilt() {
        try (DeclarationIndex index = DeclarationIndex.open(List.of(), List.of())) {
            TypeHeader list = header(Jdk.LIST, TypeHeader.Scope.BINARY);
            assertEquals(new TypeName("java.util.ArrayDeque"),
                    index.resolve(list, new SpelledName("ArrayDeque")).orElseThrow().canonicalName());

            TypeHeader torn = header(new TypeName("lib.Torn"),
                    new TypeHeader.Scope(new PackageName("lib"), List.of(),
                            List.of(new SpelledName("java.util"), new SpelledName("java.awt")), List.of()));
            CodegenException ambiguous =
                    assertThrows(CodegenException.class, () -> index.resolve(torn, new SpelledName("List")));
            assertEquals(DiagnosticCode.SG601, ambiguous.code());
            assertEquals("the type List is ambiguous between java.util.List and java.awt.List",
                    ambiguous.getMessage());
            assertEquals(Optional.empty(), ambiguous.location());
        }
    }

    /** A classpath without graphmaquina-core is reported even for a marker of a class file, which has no position. */
    @Test
    void reportsAMarkerOfAClassFileWhoseAnnotationTypeIsMissing() {
        Path jar = SourceFiles.compileToJar(directory, Map.of(OtherPackages.LIB_BASE, """
                package lib;
                public class Base {
                    @io.github.graphmaquina.annotation.GraphAction
                    public void run(Object entity) {}
                }
                """));
        try (DeclarationIndex index = DeclarationIndex.open(List.of(), List.of(jar))) {
            TypeHeader base = index.find(OtherPackages.LIB_BASE).orElseThrow();
            TypeHeader.Marker marker = base.members().get(0).markers().get(0);

            CodegenException failure = assertThrows(CodegenException.class,
                    () -> index.marks(base, marker, new TypeName(GraphAction.class.getName())));

            assertEquals(DiagnosticCode.SG601, failure.code());
            assertEquals("the marker @" + GraphAction.class.getName() + " in lib.Base cannot be recognized: "
                    + GraphAction.class.getName() + " is not on the generator classpath", failure.getMessage());
            assertEquals(Optional.empty(), failure.location());
        }
    }

    /**
     * Two jars can hold a class and a package of one name, though javac compiles neither beside the other. A type of
     * the package that another class file names is a top-level type all the same, so the access to that class says
     * nothing about it.
     */
    @Test
    void enclosesNoTypeOfAPackageInAClassNamedLikeThePackage() {
        TypeName statusType = new TypeName("fx.shop.Status");
        List<Path> jars = List.of(
                SourceFiles.compileToJar(directory.resolve("class"),
                        Map.of(Fx.NAMED_SHOP, "package fx; class shop {}"), directory.resolve("class.jar")),
                SourceFiles.compileToJar(directory.resolve("package"), Map.of(
                        statusType, "package fx.shop; public enum Status { OPEN }",
                        OtherPackages.LIB_BASE, "package lib; public class Base { public fx.shop.Status status; }"),
                        directory.resolve("package.jar")));
        try (DeclarationIndex index = DeclarationIndex.open(List.of(), jars)) {
            TypeHeader base = index.find(OtherPackages.LIB_BASE).orElseThrow();
            TypeHeader status = index.resolve(base, SpelledName.of(statusType)).orElseThrow();
            TypeHeader shop = index.find(Fx.NAMED_SHOP).orElseThrow();

            assertEquals(Optional.of("fx.shop is not public and belongs to package fx"),
                    index.inaccessibilityReason(shop, new PackageName("app")));
            assertEquals(Optional.empty(), index.inaccessibilityReason(status, new PackageName("app")));
        }
    }

    /** Closing the index closes the jars of its classpath, and so does an index that a broken source keeps shut. */
    @Test
    void closesTheJarsOfItsClasspath() {
        Path jar = SourceFiles.compileToJar(directory,
                Map.of(OtherPackages.LIB_BASE, "package lib; public class Base {}"));
        WatchedFileSystem files = new WatchedFileSystem(Optional.empty());
        DeclarationIndex index = DeclarationIndex.open(List.of(), List.of(files.watch(jar)));
        assertTrue(files.opened() > files.closed(), "no jar is open");
        index.close();
        assertEquals(files.opened(), files.closed());

        WatchedFileSystem unread = new WatchedFileSystem(Optional.empty());
        assertThrows(NullPointerException.class,
                () -> DeclarationIndex.open(Collections.singletonList(null), List.of(unread.watch(jar))));
        assertTrue(unread.opened() > 0, "no jar was opened");
        assertEquals(unread.opened(), unread.closed());
    }

    /** A public class named {@code canonicalName} whose names mean what {@code scope} gives, built by hand. */
    private static TypeHeader header(TypeName canonicalName, TypeHeader.Scope scope) {
        return new TypeHeader(canonicalName, ElementKind.CLASS, Set.of(Modifier.PUBLIC), List.of(),
                List.of(),
                List.of(), List.of(), List.of(), List.of(), scope, Optional.empty());
    }

    /**
     * Asserts that the index reads the types of {@code parametersSource}, those of a method in a source of the
     * package {@code fx} with {@code importsSource} beside {@code sources}, as {@code expected}, and that javac gives
     * the same.
     */
    private void assertParameters(String parametersSource, String importsSource, Map<TypeName, String> sources,
            List<String> expected) {
        List<Path> files = new ArrayList<>(SourceFiles.write(directory, sources));
        files.addAll(SourceFiles.write(directory, Map.of(Fx.HOST, """
                package fx;
                %s
                public class Host {
                    void run(%s) {}
                }
                """.formatted(importsSource, parametersSource))));
        assertEquals(expected, parametersAccordingToJavac(files));

        try (DeclarationIndex index = DeclarationIndex.open(SourceDeclarations.parse(directory, files), List.of())) {
            TypeHeader host = index.find(Fx.HOST).orElseThrow();
            assertEquals(expected, host.members().get(0).parameterTypes().stream()
                    .map((TypeUse use) -> index.canonicalize(host, use).render().value()).toList());
        }
    }

    /** The parameter types javac gives {@code fx.Host.run}, as it writes them. */
    private static List<String> parametersAccordingToJavac(List<Path> files) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(null, Locale.ROOT, StandardCharsets.UTF_8)) {
            JavacTask task = (JavacTask) compiler.getTask(null, fileManager, null,
                    JavacOption.line(List.of(JavacOption.NO_PROCESSING)), null,
                    fileManager.getJavaFileObjectsFromPaths(files));
            task.analyze();
            ExecutableElement run = ElementFilter.methodsIn(
                    task.getElements().getTypeElement(Fx.HOST.value()).getEnclosedElements()).get(0);
            return run.getParameters().stream()
                    .map((VariableElement parameter) -> parameter.asType().toString()).toList();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
