package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.tree.ClassTree;
import io.github.graphmaquina.codegen.CodegenException;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.FxSources;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.SourceFiles.JavacOption;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.WatchService;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.spi.FileSystemProvider;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.lang.model.element.Modifier;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies that original sources are read syntactically, with no attribution of their bodies. */
class SourceDeclarationsTest {

    private static final SourcePath NESTED_PATH = new SourcePath("fx/deep/Nested.java");

    @TempDir
    Path directory;

    @Test
    void parsesDeclarationsWhoseImportsAnnotationsAndBodiesNameTypesThatDoNotExistYet() {
        Map<TypeName, String> sources = Map.of(
                Fx.ORDERS, """
                    package fx;
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import fx.OrdersGraph.Definition;
                    import fx.OrdersGraph.*;
                    import static fx.PaymentActionsRefs.*;
                    @GenerateGraphApi
                    @Definition(state = PaymentOrderRefs.Status.class, id = PaymentOrderRefs.Id.class)
                    public interface Orders extends Base<Order, Status> {
                        default void probe() { MissingGeneratedType.run(Authorize.class); }
                    }
                    """);
        List<Path> files = SourceFiles.write(directory, sources);

        List<SourceUnit> units = SourceDeclarations.parse(directory, files);

        assertEquals(1, units.size());
        assertEquals(Fx.ORDERS_PATH, units.get(0).origin().path());
        assertEquals(1, units.get(0).tree().getTypeDecls().size());
        assertEquals("Orders", ((ClassTree) units.get(0).tree().getTypeDecls().get(0)).getSimpleName().toString());
    }

    @Test
    void failsWithJavacsOwnErrorInsteadOfReadingATruncatedTree() {
        Map<TypeName, String> sources = Map.of(
                Fx.ORDERS, """
                    package fx;
                    public interface Orders extends Base<Order, Status> {
                        void broken(
                    }
                    """);
        List<Path> files = SourceFiles.write(directory, sources);

        CodegenException failure =
                assertThrows(CodegenException.class, () -> SourceDeclarations.parse(directory, files));

        assertEquals(DiagnosticCode.SG601, failure.code());
        assertEquals("the original sources cannot be read: fx/Orders.java:4: illegal start of type",
                failure.getMessage());
        assertEquals(Fx.ORDERS_PATH, failure.location().orElseThrow().path());
        assertEquals(4L, failure.location().orElseThrow().line());
        assertEquals(1L, failure.location().orElseThrow().column());
    }

    /** Only the first error is described; the others are counted, so the user knows that fixing it is not the end. */
    @Test
    void countsTheErrorsAfterTheFirst() {
        assertEquals(" (and 1 further javac error)", furtherErrors(2));
        assertEquals(" (and 2 further javac errors)", furtherErrors(3));
    }

    /** What the refusal of {@code files} sources, each of one syntax error, says after describing the first. */
    private String furtherErrors(int files) {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        for (int at = 1; at <= files; at++) {
            sources.put(new TypeName("fx.Broken" + at), "package fx;\npublic class Broken" + at + " { int }\n");
        }
        Path root = directory.resolve("broken-" + files);
        List<Path> written = SourceFiles.write(root, sources);

        CodegenException failure =
                assertThrows(CodegenException.class, () -> SourceDeclarations.parse(root, written));

        String first = "the original sources cannot be read: fx/Broken1.java:2: <identifier> expected";
        assertTrue(failure.getMessage().startsWith(first), failure::getMessage);
        return failure.getMessage().substring(first.length());
    }

    /**
     * javac warns that a release it still reads is obsolete; a warning leaves every tree whole, so it is no refusal.
     */
    @Test
    void readsSourcesThatJavacOnlyWarnsAbout() throws IOException {
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        List<Path> files = SourceFiles.write(directory, Map.of(Fx.ORDER, FxSources.ORDER));
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(null, null, null)) {
            compiler.getTask(null, fileManager, diagnostics,
                    JavacOption.line(List.of(JavacOption.NO_PROCESSING, JavacOption.release(8),
                            new JavacOption(List.of("-d", directory.toString())))), null,
                    fileManager.getJavaFileObjectsFromPaths(files)).call();
        }
        assertEquals(Set.of(Diagnostic.Kind.WARNING), diagnostics.getDiagnostics().stream()
                .map((Diagnostic<? extends JavaFileObject> reported) -> reported.getKind())
                .collect(Collectors.toSet()));

        assertDoesNotThrow(() -> SourceDeclarations.requireNoErrors("the sources", diagnostics, Optional.empty()));
    }

    /**
     * A source header records the modifiers javac records for the same declaration read from a binary: a
     * member type of an interface is public and static, and a nested enum, record or interface is static.
     */
    @Test
    void recordsTheModifiersTheLanguageImpliesForANestedDeclaration() {
        Map<TypeName, String> sources = Map.of(Fx.OUTER, """
                package fx;
                public class Outer {
                    class Inner {}
                    enum Phase { OPEN }
                    record Pair(int left) {}
                    interface Api {
                        class Ctx {}
                        enum Mode { ON }
                    }
                    @interface Marker {
                        class Value {}
                    }
                }
                """);
        List<SourceUnit> units = SourceDeclarations.parse(directory, SourceFiles.write(directory, sources));
        Map<TypeName, Set<Modifier>> modifiers = new LinkedHashMap<>();
        try (DeclarationIndex index = DeclarationIndex.open(units, SourceFiles.classpath())) {
            for (TypeHeader header : index.sourceHeaders()) {
                modifiers.put(header.canonicalName(), header.modifiers());
            }
        }

        assertEquals(Set.of(Modifier.PUBLIC), modifiers.get(Fx.OUTER));
        assertEquals(Set.of(), modifiers.get(new TypeName("fx.Outer.Inner")));
        assertEquals(Set.of(Modifier.STATIC), modifiers.get(new TypeName("fx.Outer.Phase")));
        assertEquals(Set.of(Modifier.STATIC), modifiers.get(new TypeName("fx.Outer.Pair")));
        assertEquals(Set.of(Modifier.STATIC), modifiers.get(new TypeName("fx.Outer.Api")));
        assertEquals(Set.of(Modifier.PUBLIC, Modifier.STATIC), modifiers.get(new TypeName("fx.Outer.Api.Ctx")));
        assertEquals(Set.of(Modifier.PUBLIC, Modifier.STATIC), modifiers.get(new TypeName("fx.Outer.Api.Mode")));
        assertEquals(Set.of(Modifier.STATIC), modifiers.get(new TypeName("fx.Outer.Marker")));
        assertEquals(Set.of(Modifier.PUBLIC, Modifier.STATIC), modifiers.get(new TypeName("fx.Outer.Marker.Value")));
    }

    /**
     * An origin path is published in the export index, so it reads the same on every platform: the separator
     * of the file system it was read from becomes a forward slash. A stand-in path of a file system that separates
     * names with {@code \} plays Windows', so the test runs the same on any host.
     */
    @Test
    void spellsOriginPathsWithForwardSlashesWhateverTheSeparatorOfTheFileSystem() {
        assertEquals(NESTED_PATH, SourcePath.of(backslashPath("fx\\deep\\Nested.java")));
        assertEquals(NESTED_PATH, SourcePath.of(Path.of("fx", "deep", "Nested.java")));
    }

    /**
     * A source on another drive of a Windows host cannot be relativized against the project directory, so it keeps
     * its absolute path, still written with forward slashes. A POSIX host's file systems all separate names with
     * {@code /}, so a stand-in path of a file system that separates them with {@code \} plays that source, and the
     * test runs the same on any host.
     */
    @Test
    void writesTheAbsolutePathOfASourceOnAnotherDriveWithForwardSlashes() {
        assertEquals(new SourcePath("D:/sources/fx/Doc.java"),
                SourceDeclarations.relative(directory, backslashPath("D:\\sources\\fx\\Doc.java")));
    }

    /**
     * A path that renders as {@code text}, is already absolute and normal, and belongs to a file system that
     * separates names with a backslash. No other question is ever asked of it.
     */
    private static Path backslashPath(String text) {
        FileSystem backslash = new BackslashFileSystem();
        InvocationHandler behaviour = (Object proxy, Method method, Object[] arguments) -> switch (method.getName()) {
            case "toAbsolutePath", "normalize" -> proxy;
            case "getFileSystem" -> backslash;
            default -> answerObjectMethod(text, proxy, method, arguments);
        };
        return (Path) Proxy.newProxyInstance(Path.class.getClassLoader(), new Class<?>[] {Path.class}, behaviour);
    }

    /**
     * The answer of the path {@code proxy}, which renders as {@code text}, to a question of {@code Object}: its
     * {@code toString}, {@code hashCode} and {@code equals}. Any other method throws
     * {@code UnsupportedOperationException}, since no other question is ever asked of it.
     */
    private static Object answerObjectMethod(String text, Object proxy, Method method, Object[] arguments) {
        return switch (method.getName()) {
            case "toString" -> text;
            case "hashCode" -> text.hashCode();
            case "equals" -> proxy == arguments[0];
            default -> throw new UnsupportedOperationException(method.getName());
        };
    }

    /** A file system that only answers its separator, a backslash as on Windows. */
    private static final class BackslashFileSystem extends FileSystem {

        @Override
        public String getSeparator() {
            return "\\";
        }

        @Override
        public FileSystemProvider provider() {
            throw new UnsupportedOperationException("provider");
        }

        @Override
        public void close() {
            throw new UnsupportedOperationException("close");
        }

        @Override
        public boolean isOpen() {
            throw new UnsupportedOperationException("isOpen");
        }

        @Override
        public boolean isReadOnly() {
            throw new UnsupportedOperationException("isReadOnly");
        }

        @Override
        public Iterable<Path> getRootDirectories() {
            throw new UnsupportedOperationException("getRootDirectories");
        }

        @Override
        public Iterable<FileStore> getFileStores() {
            throw new UnsupportedOperationException("getFileStores");
        }

        @Override
        public Set<String> supportedFileAttributeViews() {
            throw new UnsupportedOperationException("supportedFileAttributeViews");
        }

        @Override
        public Path getPath(String first, String... more) {
            throw new UnsupportedOperationException("getPath");
        }

        @Override
        public PathMatcher getPathMatcher(String syntaxAndPattern) {
            throw new UnsupportedOperationException("getPathMatcher");
        }

        @Override
        public UserPrincipalLookupService getUserPrincipalLookupService() {
            throw new UnsupportedOperationException("getUserPrincipalLookupService");
        }

        @Override
        public WatchService newWatchService() {
            throw new UnsupportedOperationException("newWatchService");
        }
    }

    @Test
    void originPathsAreRelativeToTheProjectDirectory() {
        Map<TypeName, String> sources = Map.of(
                new TypeName("fx.deep.Nested"), "package fx.deep; public class Nested {}",
                new TypeName("Root"), "public class Root {}");
        List<Path> files = SourceFiles.write(directory, sources);

        List<SourceUnit> units = SourceDeclarations.parse(directory, files);

        List<SourcePath> paths = units.stream().map((SourceUnit unit) -> unit.origin().path())
                .sorted(Comparator.comparing(SourcePath::value)).toList();
        assertEquals(List.of(new SourcePath("Root.java"), NESTED_PATH), paths);
        assertTrue(units.stream().allMatch(unit -> unit.origin().line() == 1L && unit.origin().column() == 1L));
    }
}
