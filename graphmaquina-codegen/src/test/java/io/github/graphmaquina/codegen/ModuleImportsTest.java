package io.github.graphmaquina.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.RequestDocument;
import io.github.graphmaquina.codegen.model.MemberDescriptor;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.RenderedType;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.Bootstrap;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies that the generator resolves the types a single-module-import declaration brings into scope, Java 25 syntax,
 * as javac resolves them at release 25: the packages the module exports to every module and those of the modules it
 * requires transitively, below every other declaration in scope, with two modules that bring one simple name refused
 * as ambiguous. Each test reads the guard {@code fx.Rules.usable} and compares the canonical names the generator
 * recorded for its signature with the ones javac gives it. A JDK below 25 parses no module import at release 25, so
 * the tests run on JDK 25 or later only.
 */
class ModuleImportsTest {

    /** The import of the module that every other module requires. */
    private static final String JAVA_BASE = "import module java.base;\n";
    /** The result of a guard, in the tests that are about its parameters. */
    private static final String BOOLEAN = "boolean";

    @TempDir
    Path directory;

    @BeforeEach
    void requireJava25() {
        int feature = Runtime.version().feature();
        assumeTrue(feature >= 25, "module imports are Java 25 syntax; this test runs on Java " + feature);
    }

    @Test
    void resolvesTheTypesAModuleImportBrings() throws IOException {
        MemberDescriptor usable = usable(JAVA_BASE, "CompletionStage<Boolean>",
                "BigDecimal amount, List<String> names, Map.Entry<String, UUID> entry");

        assertEquals(List.of(new RenderedType("java.math.BigDecimal"),
                new RenderedType("java.util.List<java.lang.String>"),
                new RenderedType("java.util.Map.Entry<java.lang.String, java.util.UUID>")), usable.parameterTypes());
        assertEquals(new RenderedType("java.util.concurrent.CompletionStage<java.lang.Boolean>"), usable.returnType());
    }

    @Test
    void followsTheTransitiveRequirementsOfTheImportedModule() throws IOException {
        // java.sql requires java.logging transitively, and java.base only as every module does.
        MemberDescriptor usable = usable("""
            import module java.sql;
            """, BOOLEAN, "Connection connection, Level level, BigDecimal amount");

        assertEquals(List.of(new RenderedType("java.sql.Connection"), new RenderedType("java.util.logging.Level"),
                new RenderedType("BigDecimal")), usable.parameterTypes());
    }

    @Test
    void letsEveryOtherDeclarationInScopeShadowAModuleImport() throws IOException {
        // fx.Duration shadows java.time.Duration, java.awt.* shadows java.util.List and java.lang shadows nothing of
        // java.desktop's: javac reads the signature the same way.
        MemberDescriptor usable = usable("""
            import module java.base;
            import module java.desktop;
            import java.awt.*;
            import java.util.Map;
            """, BOOLEAN, "Duration duration, List names, Map<Object, String> map");

        assertEquals(List.of(new RenderedType("fx.Duration"), new RenderedType("java.awt.List"),
                new RenderedType("java.util.Map<java.lang.Object, java.lang.String>")), usable.parameterTypes());
    }

    @Test
    void refusesASimpleNameTwoModuleImportsBring() throws IOException {
        CodegenException ambiguous = assertThrows(CodegenException.class, () -> usable("""
            import module java.base;
            import module java.desktop;
            """, BOOLEAN, "List names"));

        assertEquals(DiagnosticCode.SG601, ambiguous.code(), ambiguous.getMessage());
        assertTrue(ambiguous.getMessage().contains("the type List is ambiguous between")
                && ambiguous.getMessage().contains("java.util.List")
                && ambiguous.getMessage().contains("java.awt.List"), ambiguous.getMessage());
    }

    @Test
    void importsNoPackageTheModuleExportsToNamedModulesOnly() throws IOException {
        // java.base exports jdk.internal.misc to a list of JDK modules only, and javac reports Unsafe as unknown.
        MemberDescriptor usable = usable(JAVA_BASE, BOOLEAN, "Unsafe unsafe");

        assertEquals(List.of(new RenderedType("Unsafe")), usable.parameterTypes());
    }

    @Test
    void importsNoTypeOfAnExportedPackageThatIsNotPublic() throws IOException {
        // java.util.concurrent.atomic declares Striped64, a superclass of LongAdder, for itself, and javac refuses
        // the name in any other package.
        MemberDescriptor usable = usable(JAVA_BASE, BOOLEAN, "Striped64 cells");

        assertEquals(List.of(new RenderedType("Striped64")), usable.parameterTypes());
    }

    @Test
    void leavesAModuleJavacCannotFindToJavac() throws IOException {
        MemberDescriptor usable = usable("""
            import module fx.missing;
            """, BOOLEAN, "Connection connection");

        assertEquals(List.of(new RenderedType("Connection")), usable.parameterTypes());
    }

    /**
     * The one candidate of {@code fx.Rules.usable}, a guard with {@code parametersSource} returning
     * {@code resultSource}, in a source with {@code importsSource}, as the generator reads it at release 25. The package
     * also declares {@code fx.Duration}.
     */
    private MemberDescriptor usable(String importsSource, String resultSource, String parametersSource)
            throws IOException {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        sources.put(new TypeName("fx.Duration"), "package fx;\npublic final class Duration {}\n");
        sources.put(Fx.RULES, """
            package fx;
            %s
            import io.github.graphmaquina.annotation.GraphGuard;
            public final class Rules {
                @GraphGuard
                public static %s usable(%s) { return null; }
            }
            """.formatted(importsSource, resultSource, parametersSource));
        SourceFiles.write(Folder.ORIGINALS.in(directory), sources);
        SymbolDescriptor symbol = Bootstrap.inspect(
                        new RequestDocument(directory, new CompilationId("fx:rules:main")).release(25).read())
                .symbols().stream()
                .filter((SymbolDescriptor described) -> described.qualifiedName()
                .equals(Fx.USABLE)).findFirst().orElseThrow();
        assertEquals(1, symbol.candidates().size(), symbol::toString);
        return symbol.candidates().get(0);
    }
}
