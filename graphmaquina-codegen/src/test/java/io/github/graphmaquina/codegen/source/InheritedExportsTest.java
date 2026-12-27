package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.FxSources;
import io.github.graphmaquina.codegen.fixture.Unnamed;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies which marked members of its supertypes a host exports, whether its sources or a class file declare them, and
 * where a member that has no source is reported.
 */
class InheritedExportsTest {

    /** The symbol of the hook {@code archive} of {@link Fx#HOST}. */
    private static final TypeName ARCHIVE = new TypeName("fx.HostRefs.Archive");
    private static final SourcePath HOST_PATH = new SourcePath("fx/Host.java");

    @TempDir
    Path directory;

    /**
     * A static method that shares only its name with one of a superclass overloads it, whether they differ in the
     * number of parameters, in a type or in the component of an array, so the host still inherits the other.
     */
    @Test
    void exportsTheStaticMethodsTheHostOnlyOverloads() {
        List<Path> files = SourceFiles.write(directory, Map.of(
                Fx.ORDER, FxSources.ORDER,
                Fx.STATUS, FxSources.STATUS,
                Fx.BASE_ACTIONS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GraphHook;
                    public class BaseActions {
                        @GraphHook
                        public static void archive(Order order) {}
                        @GraphHook
                        public static void send(Order order) {}
                        @GraphHook
                        public static void sort(Order[] orders) {}
                    }
                    """,
                Fx.HOST, """
                    package fx;
                    import io.github.graphmaquina.annotation.GraphBindings;
                    @GraphBindings
                    public class Host extends BaseActions {
                        public static void archive() {}
                        public static void send(Status status) {}
                        public static void sort(Status[] statuses) {}
                    }
                    """,
                new TypeName("fx.Caller"), """
                    package fx;
                    public class Caller {
                        public static void call(Order order) {
                            Host.archive(order);
                            Host.send(order);
                            Host.sort(new Order[] {order});
                        }
                    }
                    """));
        SourceFiles.Compilation compilation = SourceFiles.compileStrict(files, Folder.CLASSES.in(directory));
        assertTrue(compilation.success(), () -> compilation.messages().toString());

        assertEquals(List.of(ARCHIVE, new TypeName("fx.HostRefs.Send"), new TypeName("fx.HostRefs.Sort")),
                hostSymbols(files));
    }

    /**
     * javac refuses an interface that extends a class and a class that extends its own type parameter. The generator
     * runs first and exports what it can read, so that error is the one the user sees, not a failure of the generator
     * or the references that a symbol it left out would break.
     */
    @Test
    void leavesASupertypeOfTheWrongKindToJavac() {
        assertEquals(List.of(ARCHIVE), hostSymbols(SourceFiles.write(directory, Map.of(
                Fx.ORDER, FxSources.ORDER,
                Fx.BASE_ACTIONS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GraphHook;
                    public class BaseActions {
                        @GraphHook
                        public static void archive(Order order) {}
                    }
                    """,
                new TypeName("fx.Api"), """
                    package fx;
                    public interface Api extends BaseActions {
                        static void archive(Order order) {}
                    }
                    """,
                Fx.HOST, """
                    package fx;
                    @io.github.graphmaquina.annotation.GraphBindings
                    public class Host implements Api {}
                    """))));

        assertEquals(List.of(new TypeName("fx.HostRefs.Keep")), hostSymbols(SourceFiles.write(directory, Map.of(
                Fx.ORDER, FxSources.ORDER,
                Fx.HOST, """
                    package fx;
                    @io.github.graphmaquina.annotation.GraphBindings
                    public class Host<T> extends T {
                        @io.github.graphmaquina.annotation.GraphHook
                        public void keep(Order order) {}
                    }
                    """))));
    }

    /** Only {@code @GraphBindings} asks for the inherited bindings; any other annotation of a class does not. */
    @Test
    void exportsNoInheritedBindingsOfAClassWithoutGraphBindings() {
        assertEquals(List.of(), hostSymbols(SourceFiles.write(directory, Map.of(
                Fx.ORDER, FxSources.ORDER,
                Fx.BASE_ACTIONS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GraphHook;
                    public class BaseActions {
                        @GraphHook
                        public void archive(Order order) {}
                    }
                    """,
                Fx.HOST, """
                    package fx;
                    @Deprecated
                    public class Host extends BaseActions {}
                    """))));
    }

    /** The names of the symbols {@code files} export for the host {@code fx.Host}. */
    private List<TypeName> hostSymbols(List<Path> files) {
        return collect(directory, files, SourceFiles.classpath()).stream()
                .filter((SymbolDescriptor symbol) -> symbol.host().equals(Fx.HOST))
                .map(SymbolDescriptor::qualifiedName).toList();
    }

    /**
     * A member read from a class file has no source position, so what is said of it is said of the host that inherits
     * it: the origin of a property, and the refusal of a method that declares two roles.
     */
    @Test
    void anchorsAMemberOfABinaryBaseAtTheHost() {
        SymbolDescriptor label = collectOverBinary(directory.resolve("labels"), """
                    @io.github.graphmaquina.annotation.GraphProperty
                    public String getLabel() { return ""; }
                """).get(0);
        assertEquals(new TypeName("fx.HostRefs.Label"), label.qualifiedName());
        assertEquals(Fx.BASE, label.property().orElseThrow().declaringType());
        assertEquals(HOST_PATH, label.origin().path());
        assertEquals(3L, label.origin().line());
        assertEquals(label.origin(), label.property().orElseThrow().origin());

        CodegenException failure = assertThrows(CodegenException.class,
                () -> collectOverBinary(directory.resolve("roles"), """
                    @io.github.graphmaquina.annotation.GraphAction
                    @io.github.graphmaquina.annotation.GraphHook
                    public void run(Object entity) {}
                """));
        assertEquals(DiagnosticCode.SG604, failure.code());
        assertEquals("the member run of fx.Base declares more than one graph role: ACTION and HOOK",
                failure.getMessage());
        assertEquals(HOST_PATH, failure.location().orElseThrow().path());
        assertEquals(3L, failure.location().orElseThrow().line());
    }

    /**
     * The class file of a class of the unnamed package names a member type of another such class by its canonical name,
     * so a host of the unnamed package inherits what that member type marks.
     */
    @Test
    void exportsTheBindingsOfAMemberTypeOfABinaryOfTheUnnamedPackage() {
        Path jar = SourceFiles.compileToJar(Folder.BUILD.in(directory), Map.of(
                Unnamed.HANDLERS, """
                    public class Handlers {
                        public static class Archiving {
                            @io.github.graphmaquina.annotation.GraphHook
                            public void archive(Object entity) {}
                        }
                    }
                    """,
                Unnamed.BASE, "public class Base extends Handlers.Archiving {}\n"));
        List<Path> classpath = new ArrayList<>(SourceFiles.classpath());
        classpath.add(jar);
        List<Path> files = SourceFiles.write(directory, Map.of(Unnamed.HOST, """
                import io.github.graphmaquina.annotation.GraphBindings;
                @GraphBindings
                public class Host extends Base {}
                """));

        assertEquals(List.of(new TypeName("HostRefs.Archive")), collect(directory, files, classpath).stream()
                .map(SymbolDescriptor::qualifiedName).toList());
    }

    /** The symbols of a host of {@code root}, declared on line 3, that inherits {@code member} from a jar. */
    private static List<SymbolDescriptor> collectOverBinary(Path root, String member) {
        List<Path> classpath = new ArrayList<>(SourceFiles.classpath());
        classpath.add(SourceFiles.compileToJar(Folder.BUILD.in(root),
                Map.of(Fx.BASE, "package fx;\npublic class Base {\n" + member + "}\n"), root.resolve("base.jar")));
        return collect(root, SourceFiles.write(root, Map.of(Fx.HOST, """
                package fx;
                import io.github.graphmaquina.annotation.GraphBindings;
                @GraphBindings
                public class Host extends Base {}
                """)), classpath);
    }

    private static List<SymbolDescriptor> collect(Path root, List<Path> files, List<Path> classpath) {
        try (DeclarationIndex index = DeclarationIndex.open(SourceDeclarations.parse(root, files), classpath)) {
            return ExportDeclarations.collect(index);
        }
    }
}
