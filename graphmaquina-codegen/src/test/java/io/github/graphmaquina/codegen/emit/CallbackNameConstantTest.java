package io.github.graphmaquina.codegen.emit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.GenerationRequest;
import io.github.graphmaquina.codegen.model.GeneratedSource;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.Bootstrap;
import io.github.graphmaquina.codegen.source.SourceFiles;
import io.github.graphmaquina.name.GuardName;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the constants that hold the runtime names of the callbacks a generated symbol type exports: {@code NAME},
 * of the type of the role's name, for a guard, a hook or a condition, one constant per role when the family exports
 * several, and none for an action, which is named after the operation that runs it, nor for a property or a lookup.
 */
class CallbackNameConstantTest {

    private static final String PACKAGE = "io.github.graphmaquina.name.";

    private static final String APPROVED = """
        @GraphGuard public boolean approved(Doc doc) { return true; }
        """;

    @TempDir
    Path directory;

    @Test
    void aGuardAHookAndAConditionCarryTheirRuntimeName() {
        String refs = refsOf("""
            @GraphGuard public boolean approved(Doc doc) { return true; }
            @GraphHook public void announce(Doc doc) { }
            @GraphCondition public boolean settled(Doc doc, int level) { return true; }
            """);

        assertTrue(bodyOf(refs, "Approved").contains(constant("GuardName", "NAME", "approved")), refs);
        assertTrue(bodyOf(refs, "Announce").contains(constant("HookName", "NAME", "announce")), refs);
        assertTrue(bodyOf(refs, "Settled").contains(constant("ConditionName", "NAME", "settled")), refs);
    }

    @Test
    void anActionAndALookupCarryNoName() {
        String refs = refsOf("""
            @GraphAction public void publish(Doc doc) { }
            @GraphLookup public java.util.Optional<Doc> parent(Doc doc) { return java.util.Optional.empty(); }
            """);

        assertFalse(bodyOf(refs, "Publish").contains("NAME"), refs);
        assertFalse(bodyOf(refs, "Parent").contains("NAME"), refs);
    }

    @Test
    void aSymbolOfSeveralRolesCarriesOneNamePerRole() {
        String body = bodyOf(refsOf("""
            @GraphGuard public boolean approved(Doc doc) { return true; }
            @GraphCondition public boolean approved(Doc doc, int level) { return true; }
            """), "Approved");

        assertTrue(body.contains(constant("GuardName", "GUARD_NAME", "approved")), body);
        assertTrue(body.contains(constant("ConditionName", "CONDITION_NAME", "approved")), body);
        assertFalse(body.contains(" NAME ="), body);
    }

    @Test
    void aGuardThatIsAlsoAnActionNamesItsRole() {
        String body = bodyOf(refsOf("""
            @GraphGuard public boolean approved(Doc doc) { return true; }
            @GraphAction public void approved(Doc doc, int level) { }
            """), "Approved");

        assertTrue(body.contains(constant("GuardName", "GUARD_NAME", "approved")), body);
        assertFalse(body.contains("ACTION_NAME"), body);
        assertFalse(body.contains(" NAME ="), body);
    }

    /** Run and not only compiled: {@code equals} takes any object, so a constant of another type compiles too. */
    @Test
    void theNameFiltersATypedGuard() throws ReflectiveOperationException, IOException {
        SourceFiles.Compilation compilation = compile(APPROVED, usage("""
            public static boolean approves(java.util.Optional<io.github.graphmaquina.name.GuardName> guard) {
                return guard.filter(DocActionsRefs.Approved.NAME::equals).isPresent();
            }
            """));

        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
        URL[] classes = {directory.resolve("classes").toUri().toURL()};
        try (URLClassLoader loader = new URLClassLoader(classes, getClass().getClassLoader())) {
            Method approves = loader.loadClass("fx.Usage").getMethod("approves", Optional.class);
            assertEquals(true, approves.invoke(null, Optional.of(new GuardName("approved"))));
            assertEquals(false, approves.invoke(null, Optional.of(new GuardName("settled"))));
        }
    }

    @Test
    void theNameIsNoString() {
        SourceFiles.Compilation compilation = compile(APPROVED, usage("""
            String name() { return DocActionsRefs.Approved.NAME; }
            """));

        assertEquals(List.of("compiler.err.prob.found.req"), compilation.codes());
    }

    @Test
    void aGuardNamedStringStillCompiles() {
        SourceFiles.Compilation compilation = compile("""
            @GraphGuard public boolean string(Doc doc) { return true; }
            """, Map.of());

        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
    }

    @Test
    void aGuardNamedAsTheTypeOfItsNameStillCompiles() {
        SourceFiles.Compilation compilation = compile("""
            @GraphGuard public boolean guardName(Doc doc) { return true; }
            """, Map.of());

        assertTrue(compilation.success(), () -> String.valueOf(compilation.messages()));
    }

    /** The line that declares the constant {@code name} of the type {@code type}, which holds {@code member}. */
    private static String constant(String type, String name, String member) {
        return "public static final " + PACKAGE + type + " " + name + " = new " + PACKAGE + type + "(\"" + member
            + "\");";
    }

    private static Map<String, String> usage(String members) {
        return Map.of("fx.Usage", """
            package fx;
            public class Usage {
            %s}
            """.formatted(members.indent(4)));
    }

    private String refsOf(String members) {
        return emit(members).stream().filter((GeneratedSource source) ->
                source.qualifiedName().equals(new TypeName("fx.DocActionsRefs"))).findFirst().orElseThrow().content();
    }

    private SourceFiles.Compilation compile(String members, Map<String, String> usage) {
        List<GeneratedSource> emitted = emit(members);
        List<Path> files = new ArrayList<>(SourceFiles.write(directory.resolve("sources"), originals(members)));
        files.addAll(SourceFiles.write(directory.resolve("usage"), usage));
        for (GeneratedSource source : emitted) {
            Path file = directory.resolve("generated")
                    .resolve(source.qualifiedName().value().replace('.', '/') + ".java");
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, source.content(), StandardCharsets.UTF_8);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            files.add(file);
        }
        return SourceFiles.compileStrict(files, directory.resolve("classes"));
    }

    private List<GeneratedSource> emit(String members) {
        Path sources = directory.resolve("sources");
        SourceFiles.write(sources, originals(members));
        GenerationModel model = Bootstrap.inspect(new GenerationRequest(directory, List.of(sources),
            SourceFiles.classpath(), directory.resolve("generated"), directory.resolve("processor-generated"),
            directory.resolve("classes"), directory.resolve("work"), new CompilationId("callback-names")));
        return ApiEmitter.emit(model, new CompilationId("callback-names"));
    }

    private static Map<String, String> originals(String members) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("fx.DocStatus", "package fx; public enum DocStatus { DRAFT, PUBLISHED }");
        sources.put("fx.DocTransition", "package fx; public enum DocTransition { PUBLISH }");
        sources.put("fx.Doc", "package fx; public class Doc { }");
        sources.put("fx.Docs", """
            package fx;
            import io.github.graphmaquina.annotation.GenerateGraphApi;
            import io.github.graphmaquina.api.Machine;
            @GenerateGraphApi
            public interface Docs extends Machine<Doc, DocStatus, DocTransition> {}
            """);
        sources.put("fx.DocActions", """
            package fx;
            import io.github.graphmaquina.annotation.*;
            public class DocActions {
            %s}
            """.formatted(members.indent(4)));
        return sources;
    }

    /** The text of the symbol type {@code name}, from its declaration to the closing brace of its own body. */
    private static String bodyOf(String refs, String name) {
        int start = refs.indexOf("public static final class " + name + " ");
        int end = refs.indexOf("\n    }\n", start);
        return refs.substring(start, end);
    }
}
